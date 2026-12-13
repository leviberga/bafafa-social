package com.leviberga.bafafa.timeline;

import com.jayway.jsonpath.JsonPath;
import com.leviberga.bafafa.TestApi.User;
import com.leviberga.bafafa.TestcontainersConfiguration;
import com.leviberga.bafafa.identity.IdentityApi;
import com.leviberga.bafafa.post.domain.Post;
import com.leviberga.bafafa.post.domain.PostRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.stream.IntStream;

import static com.leviberga.bafafa.TestApi.createPost;
import static com.leviberga.bafafa.TestApi.newUser;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ExploreFlowIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    PostRepository posts;

    @Autowired
    IdentityApi identity;

    @Test
    void exploreIsPublicAndPaginatesOnlyVisiblePostsFromEveryone() throws Exception {
        User first = newUser(mvc);
        User second = newUser(mvc);
        String oldest = createPost(mvc, first, "oldest");
        String middle = createPost(mvc, second, "middle");
        String newest = createPost(mvc, first, "newest");

        mvc.perform(post("/api/v1/posts/" + oldest + "/replies")
                        .header(HttpHeaders.AUTHORIZATION, second.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"reply\"}"))
                .andExpect(status().isCreated());
        mvc.perform(put("/api/v1/posts/" + middle + "/repost")
                        .header(HttpHeaders.AUTHORIZATION, first.bearer()))
                .andExpect(status().isOk());
        String deleted = createPost(mvc, second, "deleted");
        mvc.perform(delete("/api/v1/posts/" + deleted).header(HttpHeaders.AUTHORIZATION, second.bearer()))
                .andExpect(status().isNoContent());

        String body = mvc.perform(get("/api/v1/timeline/explore").param("limit", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].kind").value("POST"))
                .andExpect(jsonPath("$.items[0].post.id").value(newest))
                .andExpect(jsonPath("$.items[0].post.author.handle").value(first.handle()))
                .andExpect(jsonPath("$.items[0].post.engagement.likedByMe").value(false))
                .andExpect(jsonPath("$.items[1].kind").value("POST"))
                .andExpect(jsonPath("$.items[1].post.id").value(middle))
                .andExpect(jsonPath("$.items[1].post.author.handle").value(second.handle()))
                .andExpect(jsonPath("$.nextCursor").value(middle))
                .andReturn().getResponse().getContentAsString();
        String cursor = JsonPath.read(body, "$.nextCursor");

        mvc.perform(get("/api/v1/timeline/explore").param("cursor", cursor).param("limit", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].kind").value("POST"))
                .andExpect(jsonPath("$.items[0].post.id").value(oldest));

        mvc.perform(get("/api/v1/timeline/explore").param("cursor", "000000000000000000000000"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.nextCursor").doesNotExist());
        mvc.perform(get("/api/v1/timeline/explore").param("cursor", "invalid"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void exploreHydratesLikesForAuthenticatedVisitors() throws Exception {
        User author = newUser(mvc);
        User visitor = newUser(mvc);
        String postId = createPost(mvc, author, "liked");
        mvc.perform(put("/api/v1/posts/" + postId + "/like")
                        .header(HttpHeaders.AUTHORIZATION, visitor.bearer()))
                .andExpect(status().isNoContent());

        mvc.perform(get("/api/v1/timeline/explore").param("limit", "1")
                        .header(HttpHeaders.AUTHORIZATION, visitor.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].post.id").value(postId))
                .andExpect(jsonPath("$.items[0].post.engagement.likedByMe").value(true));
        mvc.perform(get("/api/v1/timeline/explore").param("limit", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].post.id").value(postId))
                .andExpect(jsonPath("$.items[0].post.engagement.likedByMe").value(false));
    }

    @Test
    void exploreUsesDefaultAndMaximumLimits() throws Exception {
        User author = newUser(mvc);
        String authorId = identity.findByHandle(author.handle()).orElseThrow().id().toString();
        posts.saveAll(IntStream.range(0, 51)
                .mapToObj(i -> Post.create(authorId, "post " + i, Instant.now()))
                .toList());

        mvc.perform(get("/api/v1/timeline/explore"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(20))
                .andExpect(jsonPath("$.nextCursor").isNotEmpty());
        mvc.perform(get("/api/v1/timeline/explore").param("limit", "999"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(50))
                .andExpect(jsonPath("$.nextCursor").isNotEmpty());
        mvc.perform(get("/api/v1/timeline/explore").param("limit", "0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1));
    }
}
