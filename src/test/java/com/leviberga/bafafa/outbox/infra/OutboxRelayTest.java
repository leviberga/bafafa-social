package com.leviberga.bafafa.outbox.infra;

import com.leviberga.bafafa.outbox.domain.OutboxMessage;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OutboxRelayTest {

    private static final Instant NOW = Instant.parse("2026-01-01T12:00:00Z");

    @ParameterizedTest
    @CsvSource({"1, 1", "2, 2", "3, 4", "9, 256", "10, 300", "20, 300"})
    void failedDeliverySchedulesExponentialBackoffCappedAtFiveMinutes(int attempts, long seconds) {
        MongoTemplate mongo = mock(MongoTemplate.class);
        OutboxMessage message = failedMessage(attempts);
        when(mongo.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class),
                eq(OutboxMessage.class))).thenReturn(message);
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        OutboxRelay relay = relay(mongo, meters, 21);

        relay.poll();

        Document update = capturedUpdate(mongo);
        Document set = update.get("$set", Document.class);
        assertEquals(NOW.plusSeconds(seconds), set.get("availableAt"));
        assertFalse(set.containsKey("status"));
        assertEquals(1.0, meters.get("bafafa.outbox").tag("result", "retry").counter().count());
        assertEquals(1, update.get("$unset", Document.class).get("lockedUntil"));
    }

    @Test
    void finalFailedAttemptMovesMessageToDeadLetterWithoutRetry() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        OutboxMessage message = failedMessage(3);
        when(mongo.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class),
                eq(OutboxMessage.class))).thenReturn(message);
        SimpleMeterRegistry meters = new SimpleMeterRegistry();

        relay(mongo, meters, 3).poll();

        Document update = capturedUpdate(mongo);
        Document set = update.get("$set", Document.class);
        assertEquals(OutboxMessage.Status.DEAD, set.get("status"));
        assertFalse(set.containsKey("availableAt"));
        assertEquals(1, update.get("$unset", Document.class).get("lockedUntil"));
        assertEquals(1.0, meters.get("bafafa.outbox").tag("result", "dead").counter().count());
    }

    private static OutboxRelay relay(MongoTemplate mongo, SimpleMeterRegistry meters, int maxAttempts) {
        return new OutboxRelay(mongo, mock(ApplicationEventPublisher.class), JsonMapper.builder().build(),
                new OutboxProperties(maxAttempts, Duration.ofSeconds(1), Duration.ofMinutes(1), 1),
                meters, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static OutboxMessage failedMessage(int attempts) {
        OutboxMessage message = mock(OutboxMessage.class);
        when(message.getId()).thenReturn(new ObjectId());
        when(message.getType()).thenReturn("com.leviberga.bafafa.MissingEvent");
        when(message.getAttempts()).thenReturn(attempts);
        return message;
    }

    private static Document capturedUpdate(MongoTemplate mongo) {
        ArgumentCaptor<Update> update = ArgumentCaptor.forClass(Update.class);
        verify(mongo).updateFirst(any(Query.class), update.capture(), eq(OutboxMessage.class));
        return update.getValue().getUpdateObject();
    }
}
