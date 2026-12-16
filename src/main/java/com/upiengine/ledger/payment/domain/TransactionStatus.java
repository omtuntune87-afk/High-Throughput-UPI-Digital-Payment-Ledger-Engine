package com.upiengine.ledger.payment.domain;

public enum TransactionStatus {
    INITIATED, VALIDATING, PROCESSING, SUCCESS, FAILED, PENDING, EXPIRED, REFUNDED, REVERSED
}
