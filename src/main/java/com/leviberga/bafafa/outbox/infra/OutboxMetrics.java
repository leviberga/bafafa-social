package com.leviberga.bafafa.outbox.infra;

import com.leviberga.bafafa.outbox.domain.OutboxMessage;
import com.mongodb.MongoException;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;

@Slf4j
@Component
class OutboxMetrics {
    private final MongoTemplate mongo;
    private final Clock clock;
    private volatile Snapshot snapshot = new Snapshot(Double.NaN, Double.NaN, Double.NaN);

    OutboxMetrics(MongoTemplate mongo, MeterRegistry meters, Clock clock) {
        this.mongo = mongo;
        this.clock = clock;
        Gauge.builder("bafafa.outbox.backlog", this, m -> m.snapshot.pending())
                .tag("status", "pending").register(meters);
        Gauge.builder("bafafa.outbox.backlog", this, m -> m.snapshot.dead())
                .tag("status", "dead").register(meters);
        Gauge.builder("bafafa.outbox.lag", this, m -> m.snapshot.lagSeconds())
                .baseUnit("seconds").register(meters);
    }

    @Scheduled(fixedDelayString = "${bafafa.outbox.metrics-interval:PT5S}")
    void refresh() {
        try {
            long pending = mongo.count(status(OutboxMessage.Status.PENDING), OutboxMessage.class);
            long dead = mongo.count(status(OutboxMessage.Status.DEAD), OutboxMessage.class);
            Query oldestQuery = status(OutboxMessage.Status.PENDING)
                    .with(Sort.by(Sort.Direction.ASC, "createdAt")).limit(1);
            OutboxMessage oldest = mongo.findOne(oldestQuery, OutboxMessage.class);
            double lag = oldest == null ? 0 : Math.max(0,
                    Duration.between(oldest.getCreatedAt(), clock.instant()).toMillis() / 1000.0);
            snapshot = new Snapshot(pending, dead, lag);
        } catch (DataAccessException | MongoException e) {
            log.warn("Não foi possível atualizar as métricas do outbox", e);
            snapshot = new Snapshot(Double.NaN, Double.NaN, Double.NaN);
        }
    }

    private static Query status(OutboxMessage.Status status) {
        return Query.query(Criteria.where("status").is(status)).withHint("status_created_at");
    }

    private record Snapshot(double pending, double dead, double lagSeconds) {
    }
}
