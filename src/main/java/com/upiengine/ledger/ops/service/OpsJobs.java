package com.upiengine.ledger.ops.service;

import java.time.Clock;
import java.time.LocalDate;

import com.upiengine.ledger.ledger.service.IntegrityService;
import com.upiengine.ledger.notification.service.NotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "ledger.ops.enabled", havingValue = "true", matchIfMissing = true)
public class OpsJobs {
    private static final Logger log = LoggerFactory.getLogger(OpsJobs.class);
    private final IntegrityService integrity;
    private final NotificationService notifications;
    private final Clock clock;

    public OpsJobs(IntegrityService integrity, NotificationService notifications, Clock clock) {
        this.integrity = integrity;
        this.notifications = notifications;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${ledger.ops.integrity-delay-ms:60000}")
    public void integrityCheck() {
        var mismatches = integrity.findMismatches();
        if (mismatches.isEmpty()) {
            log.info("Integrity check OK: no balance mismatches");
        } else {
            log.error("Integrity check FAILED: {} mismatches detected", mismatches.size());
        }
    }

    @Scheduled(fixedDelayString = "${ledger.ops.settlement-delay-ms:300000}")
    public void dailySettlement() {
        var result = integrity.runDailySettlement(LocalDate.now(clock));
        log.info("Daily settlement (simulated) result={}", result);
    }

    @Scheduled(fixedDelayString = "${ledger.ops.notification-delay-ms:5000}")
    public void dispatchNotifications() {
        int sent = notifications.dispatchPending(100);
        if (sent > 0) {
            log.info("Dispatched {} simulated notifications", sent);
        }
    }
}
