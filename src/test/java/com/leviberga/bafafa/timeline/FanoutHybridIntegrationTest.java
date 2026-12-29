package com.leviberga.bafafa.timeline;

import com.leviberga.bafafa.TestcontainersConfiguration;
import com.leviberga.bafafa.TestApi.User;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;

import java.time.Duration;

import static com.leviberga.bafafa.TestApi.createPost;
import static com.leviberga.bafafa.TestApi.newUser;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertNull;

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
}
