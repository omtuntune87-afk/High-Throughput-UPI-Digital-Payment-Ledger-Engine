package com.upiengine.ledger.scheduling;

import static org.assertj.core.api.Assertions.assertThat;

import com.upiengine.ledger.ops.service.OpsJobs;
import com.upiengine.ledger.outbox.service.OutboxPublisher;
import com.upiengine.ledger.payment.service.PendingRecoveryScheduler;
import com.upiengine.ledger.support.PostgresIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;

/** Covering test: the single master property enables the real schedulers explicitly. */
@SpringBootTest(properties = {
        "ledger.scheduling.enabled=true",
        "ledger.outbox.publisher.enabled=true",
        "ledger.recovery.enabled=true",
        "ledger.ops.enabled=true"
})
@org.springframework.test.context.ActiveProfiles("test")
class SchedulingEnabledIT extends PostgresIntegrationTest {

    @Autowired
    ApplicationContext context;

    @Test
    void schedulersAreRegisteredOnlyWhenMasterPropertyIsEnabled() {
        assertThat(context.getBeansOfType(ScheduledAnnotationBeanPostProcessor.class)).hasSize(1);
        assertThat(context.getBeansOfType(OutboxPublisher.class)).hasSize(1);
        assertThat(context.getBeansOfType(PendingRecoveryScheduler.class)).hasSize(1);
        assertThat(context.getBeansOfType(OpsJobs.class)).hasSize(1);
    }
}
