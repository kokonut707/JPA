CREATE TABLE product (
                         id          BIGINT AUTO_INCREMENT PRIMARY KEY,
                         name        VARCHAR(200) NOT NULL,
                         price       BIGINT       NOT NULL,
                         status      VARCHAR(20)  NOT NULL,
                         created_at  DATETIME(6)  NOT NULL,
                         updated_at  DATETIME(6)  NOT NULL
);

CREATE TABLE stock (
                       id          BIGINT AUTO_INCREMENT PRIMARY KEY,
                       product_id  BIGINT       NOT NULL UNIQUE,
                       quantity    INT          NOT NULL,
                       created_at  DATETIME(6)  NOT NULL,
                       updated_at  DATETIME(6)  NOT NULL,
                       CONSTRAINT fk_stock_product FOREIGN KEY (product_id) REFERENCES product (id),
                       CONSTRAINT chk_stock_quantity CHECK (quantity >= 0)
);

CREATE TABLE cart_item (
                           id          BIGINT AUTO_INCREMENT PRIMARY KEY,
                           member_id   BIGINT       NOT NULL,
                           product_id  BIGINT       NOT NULL,
                           quantity    INT          NOT NULL,
                           created_at  DATETIME(6)  NOT NULL,
                           updated_at  DATETIME(6)  NOT NULL,
                           CONSTRAINT uk_cart_member_product UNIQUE (member_id, product_id),
                           CONSTRAINT fk_cart_member FOREIGN KEY (member_id) REFERENCES member (id),
                           CONSTRAINT fk_cart_product FOREIGN KEY (product_id) REFERENCES product (id)
);

CREATE TABLE orders (
                        id            BIGINT AUTO_INCREMENT PRIMARY KEY,
                        order_number  VARCHAR(30)  NOT NULL UNIQUE,
                        member_id     BIGINT       NOT NULL,
                        status        VARCHAR(20)  NOT NULL,
                        total_amount  BIGINT       NOT NULL,
                        ordered_at    DATETIME(6)  NOT NULL,
                        created_at    DATETIME(6)  NOT NULL,
                        updated_at    DATETIME(6)  NOT NULL,
                        CONSTRAINT fk_orders_member FOREIGN KEY (member_id) REFERENCES member (id)
);

CREATE TABLE order_item (
                            id            BIGINT AUTO_INCREMENT PRIMARY KEY,
                            order_id      BIGINT       NOT NULL,
                            product_id    BIGINT       NOT NULL,
                            product_name  VARCHAR(200) NOT NULL,
                            unit_price    BIGINT       NOT NULL,
                            quantity      INT          NOT NULL,
                            created_at    DATETIME(6)  NOT NULL,
                            updated_at    DATETIME(6)  NOT NULL,
                            CONSTRAINT fk_order_item_order FOREIGN KEY (order_id) REFERENCES orders (id),
                            CONSTRAINT fk_order_item_product FOREIGN KEY (product_id) REFERENCES product (id)
);

CREATE TABLE payment (
                         id               BIGINT AUTO_INCREMENT PRIMARY KEY,
                         order_id         BIGINT       NOT NULL UNIQUE,
                         idempotency_key  VARCHAR(64)  NOT NULL UNIQUE,
                         amount           BIGINT       NOT NULL,
                         status           VARCHAR(20)  NOT NULL,
                         pg_tx_id         VARCHAR(100) NULL,
                         created_at       DATETIME(6)  NOT NULL,
                         updated_at       DATETIME(6)  NOT NULL,
                         CONSTRAINT fk_payment_order FOREIGN KEY (order_id) REFERENCES orders (id)
);

CREATE TABLE delivery (
                          id              BIGINT AUTO_INCREMENT PRIMARY KEY,
                          order_id        BIGINT       NOT NULL UNIQUE,
                          receiver_name   VARCHAR(100) NOT NULL,
                          receiver_phone  VARCHAR(20)  NOT NULL,
                          zipcode         VARCHAR(10)  NOT NULL,
                          address1        VARCHAR(255) NOT NULL,
                          address2        VARCHAR(255) NULL,
                          status          VARCHAR(20)  NOT NULL,
                          created_at      DATETIME(6)  NOT NULL,
                          updated_at      DATETIME(6)  NOT NULL,
                          CONSTRAINT fk_delivery_order FOREIGN KEY (order_id) REFERENCES orders (id)
);