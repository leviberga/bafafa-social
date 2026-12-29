package com.leviberga.bafafa.timeline;

import org.springframework.boot.test.context.SpringBootTest;

/** Os mesmos cen?rios de {@link TimelineFlowIntegrationTest} com a estrat?gia push. */
@SpringBootTest(properties = "bafafa.timeline.strategy=push")
class TimelineFlowPushIntegrationTest extends TimelineFlowIntegrationTest {
}
