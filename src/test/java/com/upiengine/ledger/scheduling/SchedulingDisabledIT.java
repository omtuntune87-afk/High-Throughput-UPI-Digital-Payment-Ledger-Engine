package com.upiengine.ledger.scheduling;

import static org.assertj.core.api.Assertions.assertThat;

import com.upiengine.ledger.support.PostgresIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;

/** The test profile disables all schedulers with the single ledger.scheduling.enabled=false property. */
@SpringBootTest
@org.springframework.test.context.ActiveProfiles("test")
class SchedulingDisabledIT extends PostgresIntegrationTest {

    @Autowired
    ApplicationContext context;

    @Test
    void noScheduledTasksAreRegisteredByDefault() {
        assertThat(context.getBeansOfType(ScheduledAnnotationBeanPostProcessor.class)).isEmpty();
    }
}
