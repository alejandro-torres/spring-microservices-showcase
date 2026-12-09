package com.showcase.payment.domain.model;

/** What the gateway must do with a payment whose order has just been cancelled. */
public enum CancellationAction {

    /** Nothing: the payment was not charged and never will be, or the gateway is still deciding. */
    NONE,
    /** Cancel the intent at the gateway: it was waiting for the customer. */
    CANCEL,
    /** Return the money: it was already charged. */
    REFUND
}
