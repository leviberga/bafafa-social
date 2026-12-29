package com.leviberga.bafafa.timeline;

import com.leviberga.bafafa.TestcontainersConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;

@SpringBootTest(properties = "bafafa.timeline.strategy=push")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class FanoutPushIntegrationTest extends FanoutScenarios {
}
