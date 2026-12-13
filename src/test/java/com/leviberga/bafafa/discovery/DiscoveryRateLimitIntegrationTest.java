package com.leviberga.bafafa.discovery;

import com.leviberga.bafafa.TestApi.User;
import com.leviberga.bafafa.TestClient;
import com.leviberga.bafafa.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;

import static com.leviberga.bafafa.TestApi.newUser;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "bafafa.discovery.rate-limit.per-ip.capacity=2",
        "bafafa.discovery.rate-limit.per-ip.period=1h",
        "bafafa.discovery.rate-limit.per-user.capacity=2",
        "bafafa.discovery.rate-limit.per-user.period=1h"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class DiscoveryRateLimitIntegrationTest {

    @Autowired MockMvc mvc;

    @Test
    void limitsVisitorsByIpAndAuthenticatedRequestsByUserAcrossEndpoints() throws Exception {
        String ip = "192.0.2.77";
        for (int i = 0; i < 2; i++) {
            mvc.perform(get("/api/v1/discovery/people").param("q", "abc").with(TestClient.ip(ip)))
                    .andExpect(status().isOk());
        }
        mvc.perform(get("/api/v1/discovery/people").param("q", "abc").with(TestClient.ip(ip)))
                .andExpect(status().isTooManyRequests()).andExpect(header().exists(HttpHeaders.RETRY_AFTER));
        mvc.perform(get("/api/v1/discovery/people").param("q", "abc").with(TestClient.ip("192.0.2.78")))
                .andExpect(status().isOk());

        User user = newUser(mvc);
        mvc.perform(get("/api/v1/discovery/people").param("q", "abc")
                        .with(TestClient.ip(ip)).header(HttpHeaders.AUTHORIZATION, user.bearer()))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/discovery/suggestions")
                        .with(TestClient.ip("192.0.2.79")).header(HttpHeaders.AUTHORIZATION, user.bearer()))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/discovery/people").param("q", "abc")
                        .with(TestClient.ip("192.0.2.80")).header(HttpHeaders.AUTHORIZATION, user.bearer()))
                .andExpect(status().isTooManyRequests()).andExpect(header().exists(HttpHeaders.RETRY_AFTER));
    }

    @Test
    void suggestionsFillWithMostRecentProfilesWhenNobodyHasFollowers() throws Exception {
        User viewer = newUser(mvc);
        User older = newUser(mvc);
        awaitProfile(older);
        User newer = newUser(mvc);
        awaitProfile(newer);

        mvc.perform(get("/api/v1/discovery/suggestions").param("limit", "2")
                        .header(HttpHeaders.AUTHORIZATION, viewer.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].handle").value(newer.handle()))
                .andExpect(jsonPath("$.items[1].handle").value(older.handle()))
                .andExpect(jsonPath("$.items[0].followedByMe").value(false));
    }

    private void awaitProfile(User user) {
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                mvc.perform(get("/api/v1/profiles/" + user.handle())).andExpect(status().isOk()));
    }
}
