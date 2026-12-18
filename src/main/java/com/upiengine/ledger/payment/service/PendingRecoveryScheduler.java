package com.upiengine.ledger.payment.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "ledger.recovery.enabled", havingValue = "true", matchIfMissing = true)
public class PendingRecoveryScheduler {
    private static final Logger log = LoggerFactory.getLogger(PendingRecoveryScheduler.class);
    private final ExternalPaymentService externalPaymentService;

    public PendingRecoveryScheduler(ExternalPaymentService externalPaymentService) {
        this.externalPaymentService = externalPaymentService;
    }

    @Scheduled(fixedDelayString = "${ledger.recovery.delay-ms:5000}")
    public void recover() {
        try {
            externalPaymentService.recoverPendingTransactions();
        } catch (Exception e) {
            log.warn("Pending recovery run failed: {}", e.toString());
        }
    }
}
