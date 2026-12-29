package com.leviberga.bafafa.timeline;

import org.springframework.boot.test.context.SpringBootTest;

/** Os mesmos cenários de {@link TimelineFlowIntegrationTest} com a estratégia push. */
@SpringBootTest(properties = "bafafa.timeline.strategy=push")
class TimelineFlowPushIntegrationTest extends TimelineFlowIntegrationTest {
}
