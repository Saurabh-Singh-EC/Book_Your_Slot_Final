-- Initial schema: the tables as the application used them before migrations were introduced.
-- Never edit this file once it has run anywhere; add a new V<n>__<description>.sql instead.

CREATE TABLE user_info (
    id            INT          NOT NULL AUTO_INCREMENT,
    address       VARCHAR(255) NULL,
    email         VARCHAR(255) NULL,
    first_name    VARCHAR(255) NULL,
    last_name     VARCHAR(255) NULL,
    password      VARCHAR(255) NULL,
    token_version INT          NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_user_info_email UNIQUE (email)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE role (
    id         INT          NOT NULL AUTO_INCREMENT,
    name       VARCHAR(255) NULL,
    permission VARCHAR(255) NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_role_name UNIQUE (name)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE user_role (
    id         INT NOT NULL AUTO_INCREMENT,
    fk_role_id INT NULL,
    fk_user_id INT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_user_role_user UNIQUE (fk_user_id),
    CONSTRAINT fk_user_role_user FOREIGN KEY (fk_user_id) REFERENCES user_info (id),
    CONSTRAINT fk_user_role_role FOREIGN KEY (fk_role_id) REFERENCES role (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE reset_password (
    id        BIGINT       NOT NULL AUTO_INCREMENT,
    email     VARCHAR(255) NULL,
    date      DATETIME(6)  NULL,
    reset_url VARCHAR(255) NULL,
    PRIMARY KEY (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE movie (
    id               BIGINT        NOT NULL AUTO_INCREMENT,
    active           BIT(1)        NOT NULL,
    certificate      VARCHAR(10)   NULL,
    description      VARCHAR(2000) NULL,
    duration_minutes INT           NOT NULL,
    language         VARCHAR(50)   NULL,
    poster_url       VARCHAR(500)  NULL,
    title            VARCHAR(200)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_movie_title UNIQUE (title)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE screen (
    id   BIGINT       NOT NULL AUTO_INCREMENT,
    name VARCHAR(100) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_screen_name UNIQUE (name)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE seat (
    id           BIGINT     NOT NULL AUTO_INCREMENT,
    row_label    VARCHAR(2) NOT NULL,
    seat_number  INT        NOT NULL,
    fk_screen_id BIGINT     NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_seat_screen_row_number UNIQUE (fk_screen_id, row_label, seat_number),
    CONSTRAINT fk_seat_screen FOREIGN KEY (fk_screen_id) REFERENCES screen (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE showtime (
    id                  BIGINT                          NOT NULL AUTO_INCREMENT,
    cancellation_reason VARCHAR(500)                    NULL,
    cancelled_at        DATETIME(6)                     NULL,
    end_time            DATETIME(6)                     NOT NULL,
    price               DECIMAL(10, 2)                  NOT NULL,
    start_time          DATETIME(6)                     NOT NULL,
    status              ENUM ('SCHEDULED', 'CANCELLED') NOT NULL,
    fk_movie_id         BIGINT                          NOT NULL,
    fk_screen_id        BIGINT                          NOT NULL,
    PRIMARY KEY (id),
    INDEX idx_showtime_screen_start (fk_screen_id, start_time),
    INDEX idx_showtime_movie_start (fk_movie_id, start_time),
    CONSTRAINT fk_showtime_movie FOREIGN KEY (fk_movie_id) REFERENCES movie (id),
    CONSTRAINT fk_showtime_screen FOREIGN KEY (fk_screen_id) REFERENCES screen (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE booking (
    id                  BIGINT                          NOT NULL AUTO_INCREMENT,
    cancellation_reason VARCHAR(500)                    NULL,
    cancelled_at        DATETIME(6)                     NULL,
    cancelled_by        ENUM ('CUSTOMER', 'CINEMA')     NULL,
    created_at          DATETIME(6)                     NOT NULL,
    seat_labels         VARCHAR(200)                    NOT NULL,
    status              ENUM ('CONFIRMED', 'CANCELLED') NOT NULL,
    total_price         DECIMAL(10, 2)                  NOT NULL,
    fk_showtime_id      BIGINT                          NOT NULL,
    fk_user_id          INT                             NOT NULL,
    PRIMARY KEY (id),
    INDEX idx_booking_user_created (fk_user_id, created_at),
    CONSTRAINT fk_booking_user FOREIGN KEY (fk_user_id) REFERENCES user_info (id),
    CONSTRAINT fk_booking_showtime FOREIGN KEY (fk_showtime_id) REFERENCES showtime (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE show_seat (
    id             BIGINT                       NOT NULL AUTO_INCREMENT,
    status         ENUM ('AVAILABLE', 'BOOKED') NOT NULL,
    fk_booking_id  BIGINT                       NULL,
    fk_seat_id     BIGINT                       NOT NULL,
    fk_showtime_id BIGINT                       NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_show_seat_showtime_seat UNIQUE (fk_showtime_id, fk_seat_id),
    INDEX idx_show_seat_booking (fk_booking_id),
    CONSTRAINT fk_show_seat_seat FOREIGN KEY (fk_seat_id) REFERENCES seat (id),
    CONSTRAINT fk_show_seat_booking FOREIGN KEY (fk_booking_id) REFERENCES booking (id),
    CONSTRAINT fk_show_seat_showtime FOREIGN KEY (fk_showtime_id) REFERENCES showtime (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE notification (
    id            BIGINT                   NOT NULL AUTO_INCREMENT,
    created_at    DATETIME(6)              NOT NULL,
    message       VARCHAR(1000)            NOT NULL,
    read_at       DATETIME(6)              NULL,
    type          ENUM ('SHOW_CANCELLED')  NOT NULL,
    fk_booking_id BIGINT                   NULL,
    fk_user_id    INT                      NOT NULL,
    PRIMARY KEY (id),
    INDEX idx_notification_user_created (fk_user_id, created_at),
    CONSTRAINT fk_notification_booking FOREIGN KEY (fk_booking_id) REFERENCES booking (id),
    CONSTRAINT fk_notification_user FOREIGN KEY (fk_user_id) REFERENCES user_info (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
