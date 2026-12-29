package com.leviberga.bafafa.observability;

import com.leviberga.bafafa.BafafaApplication;
import com.leviberga.bafafa.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.beans.factory.annotation.Autowired;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(classes = BafafaApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"management.server.port=0", "bafafa.outbox.poll-interval=PT1H",
                "management.endpoints.web.exposure.include=health,prometheus,outbox,env"})
@Import(TestcontainersConfiguration.class)
@AutoConfigureMetrics
class ManagementPortIntegrationTest {
    @LocalServerPort
    int applicationPort;

    @Value("${local.management.port}")
    int managementPort;

    @Autowired
    JwtEncoder encoder;

    private final HttpClient client = HttpClient.newHttpClient();

    @Test
    void endpointsAreIsolatedByPort() throws Exception {
        assertNotEquals(applicationPort, managementPort);
        assertNotEquals(200, get(applicationPort, "/actuator/prometheus").statusCode());
        String token = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(),
                JwtClaimsSet.builder().subject("test").issuedAt(Instant.now())
                        .expiresAt(Instant.now().plusSeconds(60)).build())).getTokenValue();
        HttpRequest authenticated = HttpRequest.newBuilder(URI.create(
                        "http://127.0.0.1:" + applicationPort + "/actuator/prometheus"))
                .header("Authorization", "Bearer " + token).GET().build();
        assertNotEquals(200, client.send(authenticated, HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(200, get(applicationPort, "/actuator/health").statusCode());
        assertEquals(200, get(managementPort, "/actuator/health").statusCode());
        assertEquals(200, get(applicationPort, "/api/v1/timeline/explore").statusCode());
        HttpResponse<String> metrics = get(managementPort, "/actuator/prometheus");
        assertEquals(200, metrics.statusCode());
        assertTrue(metrics.body().contains("jvm_memory_used_bytes"));
        assertTrue(metrics.body().contains("bafafa_post_feed_query_seconds_count"));
        HttpResponse<String> outbox = get(managementPort, "/actuator/outbox");
        assertEquals(200, outbox.statusCode());
        assertTrue(outbox.body().contains("\"DEAD\""));
        assertNotEquals(200, get(applicationPort, "/actuator/outbox").statusCode());
        assertEquals(403, get(managementPort, "/actuator/env").statusCode());
        assertEquals(403, get(managementPort, "/actuator").statusCode());
    }

    private HttpResponse<String> get(int port, String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).GET().build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
