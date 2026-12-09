package com.showcase.payment.domain.exception;

import com.showcase.common.domain.exception.ErrorCategory;
import com.showcase.common.domain.exception.ErrorCode;

public enum PaymentErrorCode implements ErrorCode {

    PAYMENT_NOT_FOUND(ErrorCategory.NOT_FOUND),
    ORDER_PAYMENT_NOT_FOUND(ErrorCategory.NOT_FOUND),
    INVALID_PAYMENT_DATA(ErrorCategory.INVALID_REQUEST),
    INVALID_PAYMENT_METHOD(ErrorCategory.INVALID_REQUEST),
    INVALID_STATUS_TRANSITION(ErrorCategory.BUSINESS_RULE),
    PAYMENT_NOT_CONFIRMABLE(ErrorCategory.BUSINESS_RULE),
    /** The order was cancelled before its payment was requested: retried until the request arrives. */
    PAYMENT_NOT_YET_REQUESTED(ErrorCategory.LOCKED),
    PAYMENT_GATEWAY_UNAVAILABLE(ErrorCategory.EXTERNAL_SERVICE);

    private final ErrorCategory category;

    PaymentErrorCode(ErrorCategory category) {
        this.category = category;
    }

    @Override
    public String code() {
        return name();
    }

    @Override
    public ErrorCategory category() {
        return category;
    }
}
