-- =====================================================================
-- DOMAIN A: CATALOG & SHOW INVENTORY (7 TABLES)
-- =====================================================================

CREATE TABLE cities (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    name        VARCHAR(100) NOT NULL,
    state       VARCHAR(100) NOT NULL,
    created_at  DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_cities_name UNIQUE (name)
) ENGINE=InnoDB;

CREATE TABLE theatres (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    city_id     BIGINT       NOT NULL,
    name        VARCHAR(150) NOT NULL,
    address     VARCHAR(255) NOT NULL,
    created_at  DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT fk_theatres_city FOREIGN KEY (city_id) REFERENCES cities(id),
    INDEX idx_theatres_city (city_id)
) ENGINE=InnoDB;

CREATE TABLE screens (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    theatre_id  BIGINT       NOT NULL,
    name        VARCHAR(100) NOT NULL,
    total_seats INT          NOT NULL,
    CONSTRAINT fk_screens_theatre FOREIGN KEY (theatre_id) REFERENCES theatres(id),
    CONSTRAINT uk_screens_theatre_name UNIQUE (theatre_id, name)
) ENGINE=InnoDB;

CREATE TABLE seats (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    screen_id   BIGINT      NOT NULL,
    row_label   VARCHAR(10) NOT NULL,
    seat_number INT         NOT NULL,
    seat_type   VARCHAR(20) NOT NULL, -- REGULAR, PREMIUM, RECLINER
    CONSTRAINT fk_seats_screen FOREIGN KEY (screen_id) REFERENCES screens(id),
    CONSTRAINT uk_seats_screen_pos UNIQUE (screen_id, row_label, seat_number)
) ENGINE=InnoDB;

CREATE TABLE movies (
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    title         VARCHAR(200) NOT NULL,
    language      VARCHAR(50)  NOT NULL,
    genre         VARCHAR(100) NOT NULL,
    duration_mins INT          NOT NULL,
    release_date  DATE         NOT NULL,
    INDEX idx_movies_title (title)
) ENGINE=InnoDB;

CREATE TABLE shows (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    movie_id    BIGINT      NOT NULL,
    screen_id   BIGINT      NOT NULL,
    start_time  DATETIME(3) NOT NULL,
    end_time    DATETIME(3) NOT NULL,
    status      VARCHAR(20) NOT NULL DEFAULT 'ACTIVE', -- ACTIVE, CANCELLED
    created_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT fk_shows_movie FOREIGN KEY (movie_id) REFERENCES movies(id),
    CONSTRAINT fk_shows_screen FOREIGN KEY (screen_id) REFERENCES screens(id),
    INDEX idx_shows_movie_start (movie_id, start_time),
    INDEX idx_shows_screen_start (screen_id, start_time)
) ENGINE=InnoDB;

-- =====================================================================
-- DOMAIN B: USERS, BOOKINGS & PAYMENTS (4 TABLES + show_seats)
-- =====================================================================

CREATE TABLE users (
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    name          VARCHAR(120) NOT NULL,
    email         VARCHAR(180) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    role          VARCHAR(20)  NOT NULL DEFAULT 'USER', -- USER, ADMIN
    created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_users_email UNIQUE (email)
) ENGINE=InnoDB;

CREATE TABLE bookings (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    booking_code    VARCHAR(32)    NOT NULL,
    user_id         BIGINT         NOT NULL,
    show_id         BIGINT         NOT NULL,
    total_amount    DECIMAL(10, 2) NOT NULL,
    status          VARCHAR(30)    NOT NULL, -- PENDING_PAYMENT, CONFIRMED, EXPIRED, RELEASED, CANCELLED, REFUNDED_LATE_PAYMENT
    expires_at      DATETIME(3)    NOT NULL,
    idempotency_key VARCHAR(100)   NOT NULL,
    created_at      DATETIME(3)    NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at      DATETIME(3)    NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    CONSTRAINT fk_bookings_user FOREIGN KEY (user_id) REFERENCES users(id),
    CONSTRAINT fk_bookings_show FOREIGN KEY (show_id) REFERENCES shows(id),
    CONSTRAINT uk_bookings_code UNIQUE (booking_code),
    CONSTRAINT uk_bookings_user_idemp UNIQUE (user_id, idempotency_key),
    INDEX idx_bookings_status_expires (status, expires_at),
    INDEX idx_bookings_user_created (user_id, created_at)
) ENGINE=InnoDB;

CREATE TABLE show_seats (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    show_id     BIGINT         NOT NULL,
    seat_id     BIGINT         NOT NULL,
    price       DECIMAL(10, 2) NOT NULL,
    status      VARCHAR(20)    NOT NULL DEFAULT 'AVAILABLE', -- AVAILABLE, BOOKED
    booking_id  BIGINT         NULL,
    CONSTRAINT fk_show_seats_show FOREIGN KEY (show_id) REFERENCES shows(id),
    CONSTRAINT fk_show_seats_seat FOREIGN KEY (seat_id) REFERENCES seats(id),
    CONSTRAINT fk_show_seats_booking FOREIGN KEY (booking_id) REFERENCES bookings(id),
    CONSTRAINT uk_show_seats_show_seat UNIQUE (show_id, seat_id),
    INDEX idx_show_seats_show_status (show_id, status),
    INDEX idx_show_seats_booking (booking_id)
) ENGINE=InnoDB;

CREATE TABLE booking_seats (
    id             BIGINT AUTO_INCREMENT PRIMARY KEY,
    booking_id     BIGINT         NOT NULL,
    show_seat_id   BIGINT         NOT NULL,
    price_snapshot DECIMAL(10, 2) NOT NULL,
    CONSTRAINT fk_booking_seats_booking FOREIGN KEY (booking_id) REFERENCES bookings(id),
    CONSTRAINT fk_booking_seats_show_seat FOREIGN KEY (show_seat_id) REFERENCES show_seats(id),
    CONSTRAINT uk_booking_seats_pair UNIQUE (booking_id, show_seat_id),
    INDEX idx_booking_seats_booking (booking_id)
) ENGINE=InnoDB;

CREATE TABLE payments (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    booking_id      BIGINT         NOT NULL,
    idempotency_key VARCHAR(100)   NOT NULL,
    amount          DECIMAL(10, 2) NOT NULL,
    provider        VARCHAR(30)    NOT NULL, -- MOCK_UPI, MOCK_CARD
    status          VARCHAR(20)    NOT NULL, -- INITIATED, SUCCESS, FAILED, REFUNDED
    gateway_ref     VARCHAR(120)   NULL,
    refund_ref      VARCHAR(120)   NULL,
    created_at      DATETIME(3)    NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at      DATETIME(3)    NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    CONSTRAINT fk_payments_booking FOREIGN KEY (booking_id) REFERENCES bookings(id),
    CONSTRAINT uk_payments_idemp UNIQUE (idempotency_key),
    INDEX idx_payments_booking (booking_id),
    INDEX idx_payments_status_created (status, created_at)
) ENGINE=InnoDB;

-- =====================================================================
-- DOMAIN C: RELIABILITY & ASYNC EVENTS (2 TABLES)
-- =====================================================================

CREATE TABLE outbox_events (
    id             BIGINT AUTO_INCREMENT PRIMARY KEY,
    event_id       CHAR(36)     NOT NULL, -- UUID
    aggregate_type VARCHAR(50)  NOT NULL, -- BOOKING
    aggregate_id   BIGINT       NOT NULL,
    event_type     VARCHAR(50)  NOT NULL, -- BOOKING_CONFIRMED, BOOKING_CANCELLED, BOOKING_REFUNDED
    payload        JSON         NOT NULL,
    status         VARCHAR(20)  NOT NULL DEFAULT 'PENDING', -- PENDING, SENT, FAILED
    retry_count    INT          NOT NULL DEFAULT 0,
    created_at     DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    sent_at        DATETIME(3)  NULL,
    CONSTRAINT uk_outbox_event_id UNIQUE (event_id),
    INDEX idx_outbox_status_created (status, created_at)
) ENGINE=InnoDB;

CREATE TABLE processed_events (
    event_id     CHAR(36)    PRIMARY KEY, -- UUID
    processed_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
) ENGINE=InnoDB;
