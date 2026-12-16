package com.upiengine.ledger.common.error;

import org.springframework.http.HttpStatus;

public class InsufficientFundsException extends ApiException {
    public InsufficientFundsException(String message) {
        super(HttpStatus.CONFLICT, ErrorCode.INSUFFICIENT_FUNDS, message);
    }
}
