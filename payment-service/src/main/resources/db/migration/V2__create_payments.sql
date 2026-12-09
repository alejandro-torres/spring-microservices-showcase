CREATE TABLE payments (
    id                  BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    -- order-service order and customer-service customer. Not foreign keys: they are in other databases.
    order_id            BIGINT         NOT NULL,
    customer_id         BIGINT         NOT NULL,
    amount              NUMERIC(12, 2) NOT NULL,
    currency            VARCHAR(3)     NOT NULL,
    status              VARCHAR(30)    NOT NULL,
    -- Gateway (fake, stripe) and its reference to the intent (pi_...): filled in once the gateway creates it.
    provider            VARCHAR(20),
    provider_payment_id VARCHAR(100),
    -- The gateway's code when the charge failed (card_declined...).
    failure_code        VARCHAR(100),
    -- The order was cancelled while the payment was alive: a late success is refunded.
    order_cancelled     BOOLEAN        NOT NULL DEFAULT FALSE,
    active              BOOLEAN        NOT NULL DEFAULT TRUE,
    version             BIGINT         NOT NULL DEFAULT 0,
    created_at          TIMESTAMPTZ    NOT NULL,
    updated_at          TIMESTAMPTZ    NOT NULL,
    CONSTRAINT ck_payments_status CHECK (status IN ('PENDING', 'REQUIRES_PAYMENT_METHOD', 'REQUIRES_ACTION',
        'PROCESSING', 'SUCCEEDED', 'FAILED', 'CANCELLED', 'REFUNDED')),
    CONSTRAINT ck_payments_amount CHECK (amount > 0),
    CONSTRAINT ck_payments_currency CHECK (currency ~ '^[A-Z]{3}$'),
    -- One payment per order: two replicas processing the same request at once cannot create two.
    CONSTRAINT uk_payments_order_id UNIQUE (order_id),
    CONSTRAINT uk_payments_provider_payment_id UNIQUE (provider_payment_id)
);

CREATE INDEX idx_payments_customer_id ON payments (customer_id);
CREATE INDEX idx_payments_active_status ON payments (active, status);
