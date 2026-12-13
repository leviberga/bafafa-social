package com.leviberga.bafafa.graph;

import com.jayway.jsonpath.JsonPath;
import com.leviberga.bafafa.TestApi.User;
import com.leviberga.bafafa.TestcontainersConfiguration;
import com.leviberga.bafafa.graph.domain.Follow;
import com.leviberga.bafafa.graph.domain.FollowRepository;
import com.leviberga.bafafa.identity.IdentityApi;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.leviberga.bafafa.TestApi.newUser;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class FollowListIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired IdentityApi identity;
    @Autowired FollowRepository follows;
    @Autowired JdbcTemplate jdbc;

    @Test
    void listsFollowersAndFollowingInFollowOrderWithCursorAndViewerState() throws Exception {
        User owner = newUser(mvc);
        User first = newUser(mvc);
        User second = newUser(mvc);
        User viewer = newUser(mvc);
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                mvc.perform(get("/api/v1/profiles/me").header(HttpHeaders.AUTHORIZATION, second.bearer()))
                        .andExpect(status().isOk()));
        mvc.perform(put("/api/v1/profiles/me").header(HttpHeaders.AUTHORIZATION, second.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"Segundo\",\"bio\":\"Minha bio\"}"))
                .andExpect(status().isOk());

        follow(first, owner);
        follow(second, owner);
        follow(owner, first);
        follow(owner, second);
        follow(viewer, second);

        String firstId = id(first);
        String secondId = id(second);
        String ownerId = id(owner);
        String followerCursor = follows.findByFollowerIdAndFolloweeIdIn(secondId, List.of(ownerId))
                .getFirst().getId().toHexString();
        String followingCursor = follows.findByFollowerIdAndFolloweeIdIn(ownerId, List.of(secondId))
                .getFirst().getId().toHexString();

        for (String list : new String[]{"followers", "following"}) {
            String expectedCursor = list.equals("followers") ? followerCursor : followingCursor;
            String body = mvc.perform(get("/api/v1/profiles/" + owner.handle() + "/" + list)
                            .param("limit", "1").header(HttpHeaders.AUTHORIZATION, viewer.bearer()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items.length()").value(1))
                    .andExpect(jsonPath("$.items[0].id").value(secondId))
                    .andExpect(jsonPath("$.items[0].handle").value(second.handle()))
                    .andExpect(jsonPath("$.items[0].displayName").value("Segundo"))
                    .andExpect(jsonPath("$.items[0].bio").value("Minha bio"))
                    .andExpect(jsonPath("$.items[0].followedByMe").value(true))
                    .andExpect(jsonPath("$.items[0].email").doesNotExist())
                    .andExpect(jsonPath("$.nextCursor").value(expectedCursor))
                    .andReturn().getResponse().getContentAsString();
            String cursor = JsonPath.read(body, "$.nextCursor");

            mvc.perform(get("/api/v1/profiles/" + owner.handle() + "/" + list)
                            .param("cursor", cursor).param("limit", "1")
                            .header(HttpHeaders.AUTHORIZATION, viewer.bearer()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items.length()").value(1))
                    .andExpect(jsonPath("$.items[0].id").value(firstId))
                    .andExpect(jsonPath("$.items[0].followedByMe").value(false))
                    .andExpect(jsonPath("$.nextCursor").doesNotExist());

            mvc.perform(get("/api/v1/profiles/" + owner.handle() + "/" + list))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items.length()").value(2))
                    .andExpect(jsonPath("$.items[0].handle").value(second.handle()))
                    .andExpect(jsonPath("$.items[1].handle").value(first.handle()))
                    .andExpect(jsonPath("$.items[0].followedByMe").value(false))
                    .andExpect(jsonPath("$.items[1].followedByMe").value(false))
                    .andExpect(jsonPath("$.nextCursor").doesNotExist());

            mvc.perform(get("/api/v1/profiles/" + owner.handle() + "/" + list).param("cursor", "invalid"))
                    .andExpect(status().isBadRequest());
            mvc.perform(get("/api/v1/profiles/nao_existe_" + owner.handle() + "/" + list))
                    .andExpect(status().isNotFound());
            mvc.perform(get("/api/v1/profiles/" + owner.handle() + "/" + list)
                            .param("cursor", "000000000000000000000000"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items.length()").value(0))
                    .andExpect(jsonPath("$.nextCursor").doesNotExist());
        }
    }

    @Test
    void listsUseDefaultAndMaximumLimits() throws Exception {
        User owner = newUser(mvc);
        String ownerId = id(owner);
        List<UUID> accounts = new ArrayList<>();
        List<Follow> following = new ArrayList<>();
        List<Follow> followers = new ArrayList<>();
        try {
            for (int i = 0; i < 51; i++) {
                UUID accountId = UUID.randomUUID();
                String handle = "p" + accountId.toString().replace("-", "").substring(0, 20);
                jdbc.update("INSERT INTO identity.account (id, email, handle, password_hash) VALUES (?, ?, ?, ?)",
                        accountId, handle + "@exemplo.com", handle, "hash");
                accounts.add(accountId);
                following.add(follows.save(Follow.of(ownerId, accountId.toString(), Instant.now())));
                followers.add(follows.save(Follow.of(accountId.toString(), ownerId, Instant.now())));
            }
            for (String list : new String[]{"followers", "following"}) {
                List<Follow> relations = list.equals("followers") ? followers : following;
                String path = "/api/v1/profiles/" + owner.handle() + "/" + list;
                mvc.perform(get(path))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.items.length()").value(20))
                        .andExpect(jsonPath("$.nextCursor").value(relations.get(31).getId().toHexString()));
                mvc.perform(get(path).param("limit", "500"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.items.length()").value(50))
                        .andExpect(jsonPath("$.nextCursor").value(relations.get(1).getId().toHexString()));
                mvc.perform(get(path).param("limit", "0"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.items.length()").value(1));
            }
        } finally {
            follows.deleteAll(following);
            follows.deleteAll(followers);
            for (UUID accountId : accounts) {
                jdbc.update("DELETE FROM identity.account WHERE id = ?", accountId);
            }
        }
    }

    private void follow(User follower, User followee) throws Exception {
        mvc.perform(put("/api/v1/profiles/" + followee.handle() + "/follow")
                        .header(HttpHeaders.AUTHORIZATION, follower.bearer()))
                .andExpect(status().isNoContent());
    }

    private String id(User user) {
        return identity.findByHandle(user.handle()).orElseThrow().id().toString();
    }
}
