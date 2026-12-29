package com.leviberga.bafafa.outbox.infra;

import com.leviberga.bafafa.outbox.domain.OutboxMessage;
import org.springframework.boot.actuate.endpoint.annotation.Endpoint;
import org.springframework.boot.actuate.endpoint.annotation.ReadOperation;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/** Somente leitura e apenas na porta de gestão. */
@Component
@Endpoint(id = "outbox")
class OutboxEndpoint {

    record StatusSummary(long count, Long oldestAgeSeconds) {
    }

    private final MongoTemplate mongo;
    private final Clock clock;

    OutboxEndpoint(MongoTemplate mongo, Clock clock) {
        this.mongo = mongo;
        this.clock = clock;
    }

    @ReadOperation
    Map<String, StatusSummary> summary() {
        Map<String, StatusSummary> result = new LinkedHashMap<>();
        for (OutboxMessage.Status status : OutboxMessage.Status.values()) {
            Query query = Query.query(Criteria.where("status").is(status)).withHint("status_created_at");
            long count = mongo.count(query, OutboxMessage.class);
            OutboxMessage oldest = mongo.findOne(
                    query.with(Sort.by("createdAt")).limit(1), OutboxMessage.class);
            result.put(status.name(), new StatusSummary(count, oldest == null ? null
                    : Duration.between(oldest.getCreatedAt(), clock.instant()).toSeconds()));
        }
        return result;
    }
}
