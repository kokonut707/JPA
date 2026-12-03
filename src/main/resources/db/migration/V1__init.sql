CREATE TABLE member (
                        id          BIGINT AUTO_INCREMENT PRIMARY KEY,
                        email       VARCHAR(255) NOT NULL UNIQUE,
                        password    VARCHAR(255) NOT NULL,
                        name        VARCHAR(100) NOT NULL,
                        phone       VARCHAR(20)  NULL,
                        zipcode     VARCHAR(10)  NULL,
                        address1    VARCHAR(255) NULL,
                        address2    VARCHAR(255) NULL,
                        role        VARCHAR(20)  NOT NULL,
                        created_at  DATETIME(6)  NOT NULL,
                        updated_at  DATETIME(6)  NOT NULL
);