package com.leviberga.bafafa.outbox.infra;

import com.leviberga.bafafa.outbox.DeadLetters;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.stereotype.Component;

/** Comando de uso único: reenfileira as mensagens DEAD e encerra. */
@Slf4j
@Component
@ConditionalOnProperty("bafafa.outbox.requeue-dead")
class RequeueRunner implements ApplicationRunner {

    private final DeadLetters deadLetters;
    private final ConfigurableApplicationContext context;

    RequeueRunner(DeadLetters deadLetters, ConfigurableApplicationContext context) {
        this.deadLetters = deadLetters;
        this.context = context;
    }

    @Override
    public void run(ApplicationArguments args) {
        log.info("Outbox: {} mensagens DEAD reenfileiradas", deadLetters.requeue());
        System.exit(SpringApplication.exit(context));
    }
}
