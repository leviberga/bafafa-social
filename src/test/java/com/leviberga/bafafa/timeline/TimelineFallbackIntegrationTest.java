package com.leviberga.bafafa.timeline;

import com.jayway.jsonpath.JsonPath;
import com.leviberga.bafafa.TestApi.User;
import com.leviberga.bafafa.TestcontainersConfiguration;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.util.List;

import static com.leviberga.bafafa.TestApi.createPost;
import static com.leviberga.bafafa.TestApi.newUser;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

@SpringBootTest(properties = "bafafa.timeline.strategy=push")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class TimelineFallbackIntegrationTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    StringRedisTemplate redis;
    @Autowired
    MeterRegistry meters;

    @Test
    void removedKeyFallsBackToTheDatabaseAndRebuilds() throws Exception {
        User author = newUser(mvc);
        createPost(mvc, author, "um");
        String second = createPost(mvc, author, "dois");
        String key = FanoutScenarios.key(author);
        await().atMost(Duration.ofSeconds(10)).until(() -> redis.opsForZSet().score(key, second) != null);
        home(author);
        await().atMost(Duration.ofSeconds(10)).until(() -> redis.hasKey(key + ":ready"));

        // Prova de que a leitura vem do ZSET: um item retirado dele some do feed.
        redis.opsForZSet().remove(key, second);
        assertEquals(List.of("um"), home(author));

        redis.delete(key);
        double before = fallbacks();
        assertEquals(List.of("dois", "um"), home(author));
        assertTrue(fallbacks() > before);
        await().atMost(Duration.ofSeconds(10)).until(() -> redis.opsForZSet().score(key, second) != null);
    }

    private double fallbacks() {
        var counter = meters.find("bafafa.timeline.fallback").tag("reason", "missing").counter();
        return counter == null ? 0 : counter.count();
    }

    private List<String> home(User viewer) throws Exception {
        String body = mvc.perform(get("/api/v1/timeline/home")
                        .header(HttpHeaders.AUTHORIZATION, viewer.bearer()))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.items[*].post.text");
    }
}
