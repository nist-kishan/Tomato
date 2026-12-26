CREATE TABLE users (
    id            UUID PRIMARY KEY,
    email         VARCHAR(255) NOT NULL UNIQUE,
    role          VARCHAR(32)  NOT NULL CHECK (role IN ('CUSTOMER', 'RESTAURANT', 'RIDER', 'ADMIN')),
    password_hash VARCHAR(255) NOT NULL,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE riders (
    user_id  UUID PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
    capacity INT  NOT NULL DEFAULT 1 CHECK (capacity > 0),
    load     INT  NOT NULL DEFAULT 0,
    CONSTRAINT chk_rider_load_bounds CHECK (load BETWEEN 0 AND capacity)
);

CREATE TABLE restaurants (
    user_id UUID PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
    name    VARCHAR(255)     NOT NULL,
    lat     DOUBLE PRECISION NOT NULL,
    lng     DOUBLE PRECISION NOT NULL
);

CREATE TABLE orders (
    id             UUID PRIMARY KEY,
    customer_id    UUID             NOT NULL REFERENCES users (id),
    restaurant_id  UUID             NOT NULL REFERENCES restaurants (user_id),
    rider_id       UUID REFERENCES riders (user_id),
    status         VARCHAR(32)      NOT NULL CHECK (status IN ('PLACED', 'ACCEPTED', 'READY', 'PICKED_UP', 'DELIVERED', 'CANCELLED')),
    payment_status VARCHAR(32)      NOT NULL DEFAULT 'PENDING' CHECK (payment_status IN ('PENDING', 'PAID', 'FAILED', 'REFUNDED')),
    total          BIGINT           NOT NULL CHECK (total >= 0),
    drop_lat       DOUBLE PRECISION NOT NULL,
    drop_lng       DOUBLE PRECISION NOT NULL,
    version        INT              NOT NULL DEFAULT 0,
    created_at     TIMESTAMPTZ      NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ      NOT NULL DEFAULT now()
);

CREATE INDEX idx_orders_customer ON orders (customer_id);
CREATE INDEX idx_orders_restaurant ON orders (restaurant_id);
CREATE INDEX idx_orders_rider ON orders (rider_id);
CREATE INDEX idx_orders_status ON orders (status);

CREATE TABLE idempotency_keys (
    id           UUID PRIMARY KEY,
    customer_id  UUID         NOT NULL REFERENCES users (id),
    key          VARCHAR(255) NOT NULL,
    request_hash VARCHAR(128) NOT NULL,
    order_id     UUID         NOT NULL REFERENCES orders (id),
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_idempotency_customer_key UNIQUE (customer_id, key)
);

CREATE TABLE offers (
    id         UUID PRIMARY KEY,
    order_id   UUID        NOT NULL REFERENCES orders (id),
    rider_id   UUID        NOT NULL REFERENCES riders (user_id),
    status     VARCHAR(32) NOT NULL CHECK (status IN ('PENDING', 'ACCEPTED', 'REJECTED', 'EXPIRED')),
    expires_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX uq_offers_one_pending_per_order
    ON offers (order_id)
    WHERE status = 'PENDING';

CREATE INDEX idx_offers_rider_status ON offers (rider_id, status);
CREATE INDEX idx_offers_pending_expiry ON offers (expires_at) WHERE status = 'PENDING';

CREATE TABLE dispatch_jobs (
    id         UUID PRIMARY KEY,
    order_id   UUID        NOT NULL UNIQUE REFERENCES orders (id),
    run_at     TIMESTAMPTZ NOT NULL,
    attempts   INT         NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_dispatch_jobs_run_at ON dispatch_jobs (run_at);

CREATE TABLE payment_events (
    event_id   VARCHAR(255) PRIMARY KEY,
    order_id   UUID        NOT NULL REFERENCES orders (id),
    amount     BIGINT      NOT NULL CHECK (amount >= 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE order_events (
    id         UUID PRIMARY KEY,
    order_id   UUID        NOT NULL REFERENCES orders (id),
    type       VARCHAR(64) NOT NULL,
    detail     JSONB,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_order_events_order_created ON order_events (order_id, created_at);
