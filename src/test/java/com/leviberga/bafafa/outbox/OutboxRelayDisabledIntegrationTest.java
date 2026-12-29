package com.leviberga.bafafa.outbox;

import com.leviberga.bafafa.TestcontainersConfiguration;
import com.leviberga.bafafa.outbox.domain.OutboxMessage;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

@SpringBootTest(properties = "bafafa.outbox.relay-enabled=false")
@Import(TestcontainersConfiguration.class)
class OutboxRelayDisabledIntegrationTest {

    @Autowired
    Outbox outbox;

    @Autowired
    MongoTransactions tx;

    @Autowired
    PingListener listener;

    @Autowired
    MongoTemplate mongo;

    @Test
    void messagesStayPendingWhileTheRelayIsOff() throws Exception {
        String value = "off-" + UUID.randomUUID();

        tx.run(() -> outbox.append(new TestPing(value)));
        Thread.sleep(1500);

        assertFalse(listener.received.contains(value));
        OutboxMessage message = mongo.findOne(
                Query.query(Criteria.where("payload").regex(value)), OutboxMessage.class);
        assertEquals(OutboxMessage.Status.PENDING, message.getStatus());
    }
}
