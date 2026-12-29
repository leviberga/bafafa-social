package com.leviberga.bafafa.timeline;

import org.springframework.boot.test.context.SpringBootTest;

/** Os mesmos cen?rios de {@link TimelineFlowIntegrationTest} com hybrid; com limite 0 toda conta seguida ? celebridade. */
@SpringBootTest(properties = {"bafafa.timeline.strategy=hybrid", "bafafa.timeline.celebrity-threshold=0"})
class TimelineFlowHybridIntegrationTest extends TimelineFlowIntegrationTest {
}
