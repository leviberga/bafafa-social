package com.leviberga.bafafa.outbox.infra;

import com.leviberga.bafafa.outbox.domain.OutboxMessage;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OutboxMetricsTest {
    @Test
    void cachesIndexedSnapshotAndReportsNanAfterMongoFailure() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        Instant now = Instant.parse("2026-01-01T00:01:00Z");
        OutboxMetrics metrics = new OutboxMetrics(mongo, meters, Clock.fixed(now, ZoneOffset.UTC));
        when(mongo.count(any(Query.class), eq(OutboxMessage.class))).thenReturn(2L, 3L);
        when(mongo.findOne(any(Query.class), eq(OutboxMessage.class)))
                .thenReturn(OutboxMessage.pending("test", "{}", now.minusSeconds(30)));

        assertTrue(Double.isNaN(meters.get("bafafa.outbox.lag").gauge().value()));
        metrics.refresh();
        assertEquals(2, meters.get("bafafa.outbox.backlog").tag("status", "pending").gauge().value());
        assertEquals(3, meters.get("bafafa.outbox.backlog").tag("status", "dead").gauge().value());
        assertEquals(30, meters.get("bafafa.outbox.lag").gauge().value());
        meters.get("bafafa.outbox.lag").gauge().value();
        ArgumentCaptor<Query> countQueries = ArgumentCaptor.forClass(Query.class);
        verify(mongo, times(2)).count(countQueries.capture(), eq(OutboxMessage.class));
        assertTrue(countQueries.getAllValues().stream().allMatch(q -> "status_created_at".equals(q.getHint())));
        ArgumentCaptor<Query> oldestQuery = ArgumentCaptor.forClass(Query.class);
        verify(mongo).findOne(oldestQuery.capture(), eq(OutboxMessage.class));
        assertEquals("status_created_at", oldestQuery.getValue().getHint());
        assertEquals(1, oldestQuery.getValue().getSortObject().getInteger("createdAt"));
        assertEquals(1, oldestQuery.getValue().getLimit());

        when(mongo.count(any(Query.class), eq(OutboxMessage.class)))
                .thenThrow(new DataAccessResourceFailureException("unavailable"));
        metrics.refresh();
        assertTrue(Double.isNaN(meters.get("bafafa.outbox.lag").gauge().value()));
        assertTrue(Double.isNaN(meters.get("bafafa.outbox.backlog").tag("status", "pending").gauge().value()));
        assertTrue(Double.isNaN(meters.get("bafafa.outbox.backlog").tag("status", "dead").gauge().value()));
    }
}
