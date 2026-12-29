package com.leviberga.bafafa.timeline;

import com.leviberga.bafafa.TestcontainersConfiguration;
import com.leviberga.bafafa.TestApi.User;
import org.junit.jupiter.api.Test;
import com.jayway.jsonpath.JsonPath;
import org.springframework.http.HttpHeaders;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static com.leviberga.bafafa.TestApi.createPost;
import static com.leviberga.bafafa.TestApi.newUser;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"bafafa.timeline.strategy=hybrid", "bafafa.timeline.celebrity-threshold=1"})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class FanoutHybridIntegrationTest extends FanoutScenarios {

    @Test
    void celebrityPostsAreNotPushedToFollowers() throws Exception {
        User author = newUser(mvc);
        User fan = newUser(mvc);
        User other = newUser(mvc);
        follow(fan, author);
        follow(other, author);

        String postId = createPost(mvc, author, "famoso");

        eventually(() -> assertContains(author, postId));
        await().during(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(3))
                .untilAsserted(() -> assertNull(redis.opsForZSet().score(key(fan), postId)));
    }

    @Test
    void celebrityPostsAreMergedByDateAcrossPages() throws Exception {
        User celebrity = newUser(mvc);
        User friend = newUser(mvc);
        User fan = newUser(mvc);
        follow(fan, celebrity);
        follow(newUser(mvc), celebrity);
        follow(fan, friend);
        createPost(mvc, friend, "amigo-0");
        home(fan, null); // dispara a reconstru??o
        eventually(() -> org.junit.jupiter.api.Assertions.assertTrue(redis.hasKey(key(fan) + ":ready")));

        String first = createPost(mvc, celebrity, "famoso-1");
        String second = createPost(mvc, friend, "amigo-2");
        createPost(mvc, celebrity, "famoso-3");
        eventually(() -> assertContains(fan, second));
        assertNull(redis.opsForZSet().score(key(fan), first));

        List<String> seen = new ArrayList<>();
        String cursor = null;
        do {
            String body = home(fan, cursor);
            seen.addAll(JsonPath.read(body, "$.items[*].post.text"));
            cursor = JsonPath.parse(body).read("$.nextCursor");
        } while (cursor != null);
        assertEquals(List.of("famoso-3", "amigo-2", "famoso-1", "amigo-0"), seen);
    }

    private String home(User viewer, String cursor) throws Exception {
        var request = get("/api/v1/timeline/home").param("limit", "2")
                .header(HttpHeaders.AUTHORIZATION, viewer.bearer());
        if (cursor != null) {
            request.param("cursor", cursor);
        }
        return mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }
}
