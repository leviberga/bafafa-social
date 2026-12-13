package com.leviberga.bafafa.discovery;

import com.jayway.jsonpath.JsonPath;
import com.leviberga.bafafa.TestApi.User;
import com.leviberga.bafafa.TestClient;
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
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.stream.IntStream;

import static com.leviberga.bafafa.TestApi.newUser;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class DiscoveryFlowIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired IdentityApi identity;
    @Autowired FollowRepository follows;

    @Test
    void searchesNormalizedNamesAndHandlesInRankOrderWithOptionalViewer() throws Exception {
        String query = "ana" + UUID.randomUUID().toString().substring(0, 5);
        String emailOnly = "mail" + UUID.randomUUID().toString().replace("-", "");
        User exact = register(query, "Outra pessoa", emailOnly);
        User prefix = register(query + "extra", "Outra pessoa", "prefix");
        User name = register("nome_" + UUID.randomUUID().toString().substring(0, 8),
                "ÁNÁ" + query.substring(3), "name");
        User lessSimilar = register("outro_" + UUID.randomUUID().toString().substring(0, 8),
                "Pessoa A\u0301NA\u0301" + query.substring(3) + " diverso", "less");
        User viewer = newUser(mvc);
        mvc.perform(put("/api/v1/profiles/" + prefix.handle() + "/follow")
                        .header(HttpHeaders.AUTHORIZATION, viewer.bearer()))
                .andExpect(status().isNoContent());

        mvc.perform(get("/api/v1/discovery/people").param("q", "  @" + query.toUpperCase() + "  "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(4)))
                .andExpect(jsonPath("$.items[0].handle").value(exact.handle()))
                .andExpect(jsonPath("$.items[1].handle").value(prefix.handle()))
                .andExpect(jsonPath("$.items[2].handle").value(name.handle()))
                .andExpect(jsonPath("$.items[2].displayName").value("ÁNÁ" + query.substring(3)))
                .andExpect(jsonPath("$.items[3].handle").value(lessSimilar.handle()))
                .andExpect(jsonPath("$.items[0].id").isNotEmpty())
                .andExpect(jsonPath("$.items[0].bio").value(""))
                .andExpect(jsonPath("$.items[0].followedByMe").value(false))
                .andExpect(jsonPath("$.items[1].followedByMe").value(false))
                .andExpect(jsonPath("$.items[0].email").doesNotExist());

        mvc.perform(get("/api/v1/discovery/people").param("q", "ÁNÁ" + query.substring(3))
                        .header(HttpHeaders.AUTHORIZATION, viewer.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].followedByMe").value(false))
                .andExpect(jsonPath("$.items[1].followedByMe").value(true))
                .andExpect(jsonPath("$.items[2].followedByMe").value(false));

        mvc.perform(get("/api/v1/discovery/people").param("q", query).param("limit", "2"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(2)));
        mvc.perform(get("/api/v1/discovery/people").param("q", " @a "))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/discovery/people"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/discovery/people").param("q", emailOnly))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(0)));
    }

    @Test
    void suggestsMostFollowedExcludingSelfAndFollowedAccounts() throws Exception {
        User viewer = newUser(mvc);
        User popular = newUser(mvc);
        User next = newUser(mvc);
        User excluded = newUser(mvc);
        awaitProfile(popular.handle());
        awaitProfile(next.handle());
        awaitProfile(excluded.handle());
        String popularId = id(popular);
        String nextId = id(next);
        String excludedId = id(excluded);
        follows.saveAll(IntStream.range(0, 16)
                .mapToObj(i -> Follow.of(UUID.randomUUID().toString(), popularId, Instant.now())).toList());
        follows.saveAll(IntStream.range(0, 15)
                .mapToObj(i -> Follow.of(UUID.randomUUID().toString(), nextId, Instant.now())).toList());
        follows.saveAll(IntStream.range(0, 17)
                .mapToObj(i -> Follow.of(UUID.randomUUID().toString(), excludedId, Instant.now())).toList());
        mvc.perform(put("/api/v1/profiles/" + excluded.handle() + "/follow")
                        .header(HttpHeaders.AUTHORIZATION, viewer.bearer()))
                .andExpect(status().isNoContent());

        mvc.perform(get("/api/v1/discovery/suggestions")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/discovery/suggestions").param("limit", "2")
                        .header(HttpHeaders.AUTHORIZATION, viewer.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[0].handle").value(popular.handle()))
                .andExpect(jsonPath("$.items[1].handle").value(next.handle()))
                .andExpect(jsonPath("$.items[0].followedByMe").value(false));
    }

    private User register(String handle, String displayName, String emailPrefix) throws Exception {
        mvc.perform(post("/api/v1/auth/register").with(TestClient.newIp())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s.%s@exemplo.com","password":"senha-forte-123","handle":"%s","displayName":"%s"}
                                """.formatted(emailPrefix, handle, handle, displayName)))
                .andExpect(status().isCreated());
        String body = mvc.perform(post("/api/v1/auth/login").with(TestClient.newIp())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"identifier":"%s","password":"senha-forte-123"}
                                """.formatted(handle)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        awaitProfile(handle);
        return new User(handle, JsonPath.read(body, "$.accessToken"));
    }

    private void awaitProfile(String handle) {
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                mvc.perform(get("/api/v1/profiles/" + handle)).andExpect(status().isOk()));
    }

    private String id(User user) {
        return identity.findByHandle(user.handle()).orElseThrow().id().toString();
    }
}
