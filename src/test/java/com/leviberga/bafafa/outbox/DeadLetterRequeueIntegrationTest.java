package com.leviberga.bafafa.outbox;

import com.leviberga.bafafa.TestcontainersConfiguration;
import com.leviberga.bafafa.outbox.domain.OutboxMessage;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.time.Duration;
import java.util.Date;
import java.util.UUID;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class DeadLetterRequeueIntegrationTest {

    @Autowired
    DeadLetters deadLetters;

    @Autowired
    PingListener listener;

    @Autowired
    MongoTemplate mongo;

    @Test
    void requeuedDeadMessageIsDelivered() {
        String value = "dead-" + UUID.randomUUID();
        ObjectId id = new ObjectId();
        mongo.insert(new Document("_id", id)
                .append("type", TestPing.class.getName())
                .append("payload", "{\"value\":\"" + value + "\"}")
                .append("status", "DEAD")
                .append("attempts", 8)
                .append("createdAt", new Date())
                .append("availableAt", new Date()), "outbox_messages");

        assertTrue(deadLetters.requeue() >= 1);

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            assertTrue(listener.received.contains(value));
            assertEquals(OutboxMessage.Status.DONE, mongo.findById(id, OutboxMessage.class).getStatus());
        });
    }
}
