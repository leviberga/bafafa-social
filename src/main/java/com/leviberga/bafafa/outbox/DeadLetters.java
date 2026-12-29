package com.leviberga.bafafa.outbox;

import com.leviberga.bafafa.outbox.domain.OutboxMessage;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import java.time.Clock;

@Service
public class DeadLetters {

    private final MongoTemplate mongo;
    private final Clock clock;

    public DeadLetters(MongoTemplate mongo, Clock clock) {
        this.mongo = mongo;
        this.clock = clock;
    }

    /** Devolve as mensagens DEAD para a fila, com as tentativas zeradas. Retorna quantas foram reenfileiradas. */
    public long requeue() {
        return mongo.updateMulti(
                Query.query(Criteria.where("status").is(OutboxMessage.Status.DEAD)),
                new Update()
                        .set("status", OutboxMessage.Status.PENDING)
                        .set("attempts", 0)
                        .set("availableAt", clock.instant())
                        .unset("lockedUntil"),
                OutboxMessage.class).getModifiedCount();
    }
}
