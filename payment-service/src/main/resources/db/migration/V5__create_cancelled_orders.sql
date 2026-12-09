-- Orders cancelled before their payment was requested (order.cancelled and order.payment-requested travel by
-- different queues): the payment is then created already cancelled and no intent is opened at the gateway.
CREATE TABLE cancelled_orders (
    order_id     BIGINT      PRIMARY KEY,
    cancelled_at TIMESTAMPTZ NOT NULL
);
