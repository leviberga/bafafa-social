package com.leviberga.bafafa.timeline;

import com.jayway.jsonpath.JsonPath;
import com.leviberga.bafafa.TestApi.User;
import com.leviberga.bafafa.post.PostCreated;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Set;
import java.util.UUID;

import static com.leviberga.bafafa.TestApi.createPost;
import static com.leviberga.bafafa.TestApi.newUser;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Comum a push e hybrid; o limite de celebridade só existe em hybrid. */
abstract class FanoutScenarios {

    @Autowired
    MockMvc mvc;
    @Autowired
    StringRedisTemplate redis;
    @Autowired
    ApplicationEventPublisher events;

    @Test
    void postAndRepostReachFollowersAndAuthor() throws Exception {
        User author = newUser(mvc);
        User fan = newUser(mvc);
        follow(fan, author);

        String postId = createPost(mvc, author, "novo");
        eventually(() -> {
            assertContains(author, postId);
            assertContains(fan, postId);
        });

        String body = mvc.perform(put("/api/v1/posts/" + postId + "/repost")
                        .header(HttpHeaders.AUTHORIZATION, fan.bearer()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String repostId = JsonPath.read(body, "$.id");
        eventually(() -> assertContains(fan, repostId));
    }

    @Test
    void followBackfillsAndUnfollowDeletesTheFeed() throws Exception {
        User author = newUser(mvc);
        User fan = newUser(mvc);
        String postId = createPost(mvc, author, "antigo");

        follow(fan, author);
        eventually(() -> assertContains(fan, postId));

        mvc.perform(delete("/api/v1/profiles/" + author.handle() + "/follow")
                        .header(HttpHeaders.AUTHORIZATION, fan.bearer()))
                .andExpect(status().isNoContent());
        eventually(() -> assertEquals(Boolean.FALSE, redis.hasKey(key(fan))));
    }

    @Test
    void duplicateDeliveryDoesNotDuplicateAndSizeIsCapped() {
        String author = UUID.randomUUID().toString();
        String key = "timeline:v1:" + author;
        Instant start = Instant.parse("2026-01-01T00:00:00Z");
        for (int i = 0; i < 805; i++) {
            events.publishEvent(new PostCreated("item-" + i, author, start.plusSeconds(i)));
        }
        events.publishEvent(new PostCreated("item-804", author, start.plusSeconds(804)));

        assertEquals(800, redis.opsForZSet().zCard(key));
        assertNull(redis.opsForZSet().score(key, "item-4"));
        assertEquals(Set.of("item-804"), redis.opsForZSet().reverseRange(key, 0, 0));
    }

    static String key(User user) {
        String claims = new String(Base64.getUrlDecoder().decode(user.token().split("\\.")[1]), StandardCharsets.UTF_8);
        return "timeline:v1:" + JsonPath.<String>read(claims, "$.sub");
    }

    void assertContains(User user, String itemId) {
        org.junit.jupiter.api.Assertions.assertNotNull(redis.opsForZSet().score(key(user), itemId));
    }

    void follow(User follower, User followee) throws Exception {
        mvc.perform(put("/api/v1/profiles/" + followee.handle() + "/follow")
                        .header(HttpHeaders.AUTHORIZATION, follower.bearer()))
                .andExpect(status().isNoContent());
    }

    static void eventually(org.awaitility.core.ThrowingRunnable assertion) {
        await().atMost(Duration.ofSeconds(10)).untilAsserted(assertion);
    }
}
