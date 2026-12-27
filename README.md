# Shop Order System

[![CI](https://github.com/kokonut707/JPA/actions/workflows/ci.yml/badge.svg)](https://github.com/kokonut707/JPA/actions/workflows/ci.yml)

**Java 21 / Spring Boot**로 만드는 이커머스 주문 백엔드입니다. 실제 이커머스 플랫폼을 개발하며 겪었던 문제인 **재고 동시성, 주문 상태 관리, 결제 멱등성, 쿼리 성능**을 중심으로 설계했습니다.

> 진행 상태: 주문·결제·배송·인증·미결제 주문 자동 취소, CI, Docker 실행 환경, AWS EC2 배포까지 완료. 일 매출 집계 배치와 SQL 튜닝은 예정입니다. [로드맵](#로드맵)과 [개발 일지](#개발-일지)를 참고하세요.

## 프로젝트 목표

| 주제 | 이 프로젝트에서 보여주려는 것 |
|---|---|
| 주문 흐름 | 장바구니 → 주문 → 재고 차감 → 결제 → 배송, 그리고 취소 시 재고 복구 |
| 동시성 | 동시 주문에서도 재고 초과 판매가 없음 (멀티 스레드 테스트로 검증) |
| 데이터 정합성 | 주문 항목의 가격 스냅샷, DB 제약 조건을 최후의 방어선으로 사용 |
| 결제 | 멱등성 키(Idempotency Key)로 중복 결제 방지 (모의 PG) |
| 인증·권한 | JWT 로그인, 역할(`USER`/`ADMIN`) 기반 접근 제어 |
| 배치 | 미결제 주문 자동 취소(적용), 일 매출 집계(예정) |
| SQL 튜닝 (예정) | 주문 10만 건 이상에서 `EXPLAIN` 전후 비교 |
| 운영 | Dockerfile·Docker Compose(적용), GitHub Actions CI(적용), AWS EC2 배포(적용) |

## 기술 스택

| 영역 | 기술 | 선택 이유 |
|---|---|---|
| 언어 / 프레임워크 | Java 21, Spring Boot 4.x, Gradle | 기업용 백엔드에서 널리 쓰이는 스택 |
| 영속성 | Spring Data JPA, MySQL 8 | 주문·재고·결제 같은 관계형 데이터에 적합 |
| 스키마 관리 | Flyway | 스키마와 인덱스 변경을 SQL 파일로 버전 관리하고 PR에서 리뷰 가능 |
| 실행 환경 | Docker, Docker Compose | 명령어 한 번으로 앱과 DB 실행 |
| 테스트 | JUnit 5, Mockito, Testcontainers(MySQL) | 단위 테스트는 Mockito로, 동시성은 실제 MySQL 컨테이너에서 검증 |
| 인증 | Spring Security, JWT(Nimbus, HS256) | 세션 없는 토큰 방식. 서명·만료 검증은 검증된 라이브러리에 맡김 |
| CI | GitHub Actions | push와 PR마다 Testcontainers(MySQL)를 포함한 전체 테스트 실행 |
| 예정 | 일 매출 집계 배치, SQL 튜닝 | [로드맵](#로드맵) 참고 |

## 아키텍처

```mermaid
flowchart LR
    Client["클라이언트<br/>(HTTP, Bearer JWT)"] --> App
    subgraph Server["서버 (Docker Compose, AWS EC2)"]
        App["shop-app<br/>Spring Boot REST API<br/>JWT 인증, 주문 만료 스케줄러"] -->|JDBC| DB[("shop-mysql<br/>MySQL 8.0")]
    end
    Flyway["Flyway 마이그레이션"] -.->|앱 시작 시 적용| DB
    CI["GitHub Actions CI"] -.->|push, PR마다 테스트 실행<br/>Testcontainers MySQL| Repo["GitHub 저장소"]
```

앱은 하나의 Spring Boot 프로세스이고, DB는 같은 호스트의 별도 컨테이너입니다. 스키마는 앱이 시작할 때 Flyway가 적용합니다. 점검과 운영 절차는 [서버 운영 가이드](docs/operations-guide.md)에 있습니다.

## 주문 상태 전이

주문은 아래 전이만 허용합니다. 전이 규칙은 서비스 계층이 아니라 `Order` 엔티티의 도메인 메서드 안에 두어, 잘못된 전이를 한 곳에서 막습니다.

```mermaid
stateDiagram-v2
    [*] --> PENDING
    PENDING --> PAID: 결제 성공
    PENDING --> CANCELED: 사용자 취소 / 30분 만료
    PAID --> SHIPPED: 출고
    PAID --> CANCELED: 출고 전 취소
    SHIPPED --> DELIVERED: 배송 완료
    DELIVERED --> [*]
    CANCELED --> [*]
```

| 현재 상태 | 가능한 다음 상태 |
|---|---|
| `PENDING` | `PAID`, `CANCELED` |
| `PAID` | `SHIPPED`, `CANCELED` |
| `SHIPPED` | `DELIVERED` |
| `DELIVERED`, `CANCELED` | 없음 (종료 상태) |

취소하면 재고를 복구합니다. 30분 이상 결제되지 않은 주문은 스케줄러가 5분마다 찾아 자동으로 취소하고 재고를 복구합니다.

## 데이터베이스 설계 (ERD)

```mermaid
erDiagram
    MEMBER ||--o{ ORDERS : places
    MEMBER ||--o{ CART_ITEM : has
    PRODUCT ||--o{ CART_ITEM : "added to"
    PRODUCT ||--|| STOCK : "has"
    PRODUCT ||--o{ ORDER_ITEM : "ordered as"
    ORDERS ||--|{ ORDER_ITEM : contains
    ORDERS ||--o| PAYMENT : "paid by"
    ORDERS ||--|| DELIVERY : "shipped via"

    MEMBER {
        bigint id PK
        varchar email UK
        varchar password
        varchar name
        varchar phone
        varchar zipcode
        varchar address1
        varchar address2
        varchar role
    }
    PRODUCT {
        bigint id PK
        varchar name
        bigint price
        varchar status
    }
    STOCK {
        bigint id PK
        bigint product_id FK, UK
        int quantity "CHECK quantity >= 0"
    }
    CART_ITEM {
        bigint id PK
        bigint member_id FK
        bigint product_id FK
        int quantity
    }
    ORDERS {
        bigint id PK
        varchar order_number UK
        bigint member_id FK
        varchar status
        bigint total_amount
        datetime ordered_at
    }
    ORDER_ITEM {
        bigint id PK
        bigint order_id FK
        bigint product_id FK
        varchar product_name "스냅샷"
        bigint unit_price "스냅샷"
        int quantity
    }
    PAYMENT {
        bigint id PK
        bigint order_id FK, UK
        varchar idempotency_key UK
        bigint amount
        varchar status
        varchar pg_tx_id
    }
    DELIVERY {
        bigint id PK
        bigint order_id FK, UK
        varchar receiver_name
        varchar receiver_phone
        varchar zipcode
        varchar address1
        varchar address2
        varchar status
    }
```

모든 테이블에는 `created_at`, `updated_at`이 있습니다 (가독성을 위해 위 그림에서는 생략).

### 주요 설계 결정

- **가격 스냅샷**: `order_item.product_name`, `unit_price`를 주문 시점에 복사합니다. 이후 상품 가격이 바뀌어도 과거 주문 금액은 변하지 않습니다.
- **배송지 스냅샷**: 회원 주소는 주문 화면에 미리 채워 주는 기본값일 뿐이고, 실제 주문의 배송지는 `delivery`에 복사해 저장합니다. 회원이 주소를 수정해도 과거 주문은 영향을 받지 않습니다.
- **재고 테이블 분리**: `stock`에만 행 락이나 조건부 UPDATE를 걸기 때문에 `product` 조회·수정과 서로 간섭하지 않습니다.
- **DB 제약 조건을 최후의 방어선으로 사용**: 재고의 `CHECK (quantity >= 0)`, `order_number`와 `payment.idempotency_key`의 `UNIQUE`로, 애플리케이션 버그나 동시 요청이 있어도 데이터가 깨지지 않게 합니다.
- **결제는 주문과 1:1**: 주문당 결제 레코드는 하나이고 `payment.order_id`에 `UNIQUE`를 걸어, 한 주문이 두 번 결제되는 것을 DB 수준에서도 막습니다. 결제가 실패하면 주문은 `PENDING`으로 두고 같은 결제 레코드로 재시도합니다. 시도 이력을 모두 남기는 구조(1:N)는 [향후 과제](#향후-과제)로 남겼습니다.
- **인덱스는 일부러 나중에 추가**: 목록·집계 쿼리용 복합 인덱스는 튜닝 단계에서 추가해, 전후 비교가 수치로 남게 합니다. FK 컬럼은 InnoDB가 자동으로 인덱스를 만듭니다.
- **현재 범위 밖**: 회원 탈퇴·휴면 상태와 soft delete는 [향후 과제](#향후-과제)로 남겼습니다.
- **회원가입 보안과 중복 처리**: 비밀번호는 BCrypt 해시로만 저장하고 응답에는 포함하지 않습니다. 가입 시 권한은 항상 `USER`로 고정해 요청으로 관리자 권한을 얻을 수 없습니다. 이메일은 소문자로 정규화하며, 중복은 `existsByEmail`로 먼저 걸러내고 동시 요청은 DB `UNIQUE` 제약이 최종 방어합니다.
- **상품 삭제는 `HIDDEN` 처리**: `order_item`이 상품을 FK로 참조하므로 물리 삭제하면 주문 이력 조회가 깨집니다. 그래서 삭제 대신 숨김 상태로 바꿔 주문 이력(FK)을 보존합니다.
- **품절은 상태로 저장하지 않음**: 재고 차감은 `stock` 행만 원자적으로 수정하므로, 상품 상태에 품절을 따로 저장하면 동시 요청과 주문 취소 때 재고와 상태가 어긋날 수 있습니다. 품절 여부는 재고 수량(`stock.quantity`)으로 판단합니다.
- **목록 조회 N+1 회피**: 상품 목록은 페이지의 상품 ID를 모아 재고를 `IN` 쿼리 한 번으로 조회합니다. 상품 수와 관계없이 재고 조회 쿼리는 1번입니다.
- **장바구니는 ID만 참조**: `cart_item`은 회원과 상품을 연관관계 없이 ID로만 갖습니다. `(member_id, product_id)` UNIQUE 제약이 동시 중복 담기의 최후 방어선이고, 같은 상품을 다시 담으면 수량을 합산합니다(최대 999). 숨김 처리된 상품은 장바구니에 보이지만 합계에서는 제외합니다.
- **소유권 검사는 쿼리 조건으로**: `findByIdAndMemberId`, `findByOrderNumberAndMemberId`처럼 소유자를 조회 조건에 넣어, 남의 장바구니 항목이나 주문은 존재하지 않는 것처럼 `404`로 응답합니다. 존재 여부가 노출되지 않습니다.
- **주문 생성 흐름**: 같은 상품은 수량을 합치고 상품 ID 오름차순으로 처리합니다(여러 상품 주문에서 재고 행을 항상 같은 순서로 갱신해 데드락을 피하기 위해). 상품은 `IN` 쿼리 한 번으로 조회한 뒤, 항목마다 판매 가능 여부 확인 → 재고 차감 → 이름·가격 스냅샷 순으로 진행합니다. 중간에 예외가 나면 트랜잭션 전체가 롤백되어 재고가 원복됩니다.
- **배송지 결정**: 요청에 배송지가 있으면 그것을, 없으면 회원 프로필을 `delivery`에 복사합니다. 프로필도 비어 있으면 `DELIVERY_INFO_REQUIRED`(400)로 거절합니다.
- **주문번호**: `yyyyMMdd` + 무작위 숫자 7자리(15자리, 예: `202612060971971`)입니다. 생성 후 `existsByOrderNumber`로 확인하고 겹치면 최대 5번 다시 만들며, `UNIQUE` 제약이 최후 방어선입니다. 주문 시각은 한 번만 읽어 번호의 날짜와 `ordered_at`이 항상 같은 날을 가리킵니다. 내부 키 `orders.id`와 고객용 `order_number`를 분리했습니다.
- **재고 차감은 조건부 UPDATE 한 문장**: `UPDATE stock SET quantity = quantity - :n WHERE product_id = :id AND quantity >= :n`을 실행하고, 갱신된 행이 0건이면 재고 부족(`OUT_OF_STOCK`)으로 처리합니다. 조건 확인과 차감이 SQL 한 문장이라 읽고-계산하고-쓰는 사이의 틈이 없어 동시 요청에서도 초과 판매가 생기지 않습니다. 비관적 락과 비교한 결과는 [4일차](#4일차-동시성-제어와-주문-취소)에 있습니다. 벌크 UPDATE는 `@LastModifiedDate`가 적용되지 않아 `updated_at`을 직접 넣습니다.
- **주문 취소는 주문 행을 잠그고, 재고는 UPDATE로 복원**: 취소는 "상태를 읽고, 취소 가능 여부를 판단하고, 재고를 되돌리는" 읽기 후 판단 구조입니다. 그래서 주문 행을 `SELECT ... FOR UPDATE`로 읽어 같은 주문의 동시 취소를 직렬화하고(재고 이중 복원 방지), 상태 전이 규칙은 `OrderStatus` 한 곳에만 둡니다. 재고 복원은 `quantity = quantity + :n` UPDATE로 처리하며, 상품 ID 순서로 갱신합니다. 단순 카운터는 조건부 UPDATE, 상태 규칙이 따라오는 데이터는 락으로 나눈 선택입니다.
- **주문 목록 조회의 N+1은 `@BatchSize`로 해결**: 주문마다 항목을 지연 로딩하면 쿼리가 `2 + 주문 수`번 나갑니다(목록 1, 개수 1, 항목 N). `Order.items`에 `@BatchSize(size = 100)`을 붙여 페이지의 주문 ID를 모아 항목을 `IN` 쿼리 한 번으로 읽으므로, 페이지 크기와 상관없이 3개(목록, 개수, 항목)로 일정합니다. 컬렉션 `fetch join`은 페이징이 메모리에서 처리되어 쓰지 않았습니다. 상세 조회는 `@EntityGraph`로 주문과 항목을 한 번에 가져옵니다. 전후 수치는 [개발 일지](#개발-일지)의 6일차에 있습니다.

### 결제, 배송, 자동 취소 설계

- **멱등성 키**: 결제 API는 `Idempotency-Key` 헤더가 필수입니다(비어 있거나 64자를 넘으면 `400`). 같은 키와 같은 주문으로 다시 요청하면 PG를 다시 호출하지 않고 저장된 결과를 그대로 돌려주고, 같은 키로 다른 주문을 결제하려 하면 `409`입니다. 결제 금액은 요청이 아니라 주문 합계에서 가져옵니다.
- **동시 결제는 주문 행 락으로 직렬화**: 결제는 주문 행을 `SELECT ... FOR UPDATE`로 먼저 읽습니다. 같은 키 요청이 동시에 와도 먼저 온 요청이 끝난 뒤에 나머지가 저장된 결과를 읽으므로 PG는 한 번만 호출됩니다. 결제에는 "처리 중" 같은 중간 상태가 필요하지 않습니다. 이 잠금 조회가 트랜잭션의 첫 쿼리여야 하는 이유는, MySQL `REPEATABLE READ`가 첫 일반 조회 시점의 스냅샷을 쓰기 때문입니다. 서로 다른 주문에 같은 키가 동시에 오는 경우는 `payment.idempotency_key`의 `UNIQUE` 제약이 최후 방어선이고, 충돌은 `409`로 바꿉니다.
- **결제 실패는 `200` + `status: FAILED`**: 실패한 결제도 결제 행으로 남겨야 하므로 예외로 롤백하지 않습니다. 주문은 `PENDING`을 유지하고, 같은 키로 다시 요청하면 실패 결과를 그대로 돌려주며, 새 키로 요청하면 같은 결제 행을 재사용해 다시 시도합니다.
- **환불은 마지막에**: 결제 완료 주문을 취소하면 주문 취소, 재고 복원, PG 환불, 결제 `REFUNDED`가 한 트랜잭션입니다. PG 호출은 되돌릴 수 없으므로 DB에서 실패할 수 있는 재고 복원을 먼저 하고 환불은 마지막에 부릅니다. 환불이 거절되면(`REFUND_FAILED`, `502`) 롤백되어 주문은 `PAID`, 재고는 그대로 남습니다.
- **출고·배송 완료는 주문과 배송을 함께 전이**: `/api/admin/orders/**`에서 주문(`PAID → SHIPPED → DELIVERED`)과 배송(`READY → SHIPPING → DELIVERED`)을 같은 트랜잭션에서 바꾸며, 규칙은 `OrderStatus`, `DeliveryStatus`에만 있습니다. 주문 행을 잠그고 처리하므로 같은 주문의 출고와 취소가 동시에 와도 하나만 성공하고, 출고된 주문은 취소할 수 없습니다. 관리자 경로를 `/api/admin/**`로 모아 ADMIN 권한을 한 줄로 걸 수 있게 했습니다(6일차에 적용).

- **미결제 주문 자동 취소**: `@Scheduled`가 5분마다 30분 넘게 `PENDING`인 주문을 오래된 순으로 최대 100건 찾고, 주문마다 별도 트랜잭션에서 취소합니다. 취소할 때 주문 행을 `FOR UPDATE`로 잠그고 상태와 시간을 다시 확인하므로, 조회한 뒤 결제된 주문은 건너뜁니다. 결제와 같은 주문 행 락을 쓰기 때문에 결제와 취소가 동시에 와도 하나만 이기고, 서버가 여러 대여도 같은 주문을 두 번 취소하지 않습니다. 한 주문이 실패해도 기록만 하고 나머지를 계속 처리합니다. 간격과 한도는 `app.order.expiration.*`로 바꿀 수 있습니다.

## 프로젝트 구조

```
com.example.shop
├─ common      (ApiResponse, ErrorCode, BusinessException, BaseTimeEntity, 예외 처리)
├─ member
├─ product     (Product, Stock)
├─ cart        (CartItem)
├─ order       (Order, OrderItem, Delivery, OrderStatus)
├─ payment     (PgClient 인터페이스, MockPgClient)
├─ auth        (로그인, JWT 발급)
└─ batch       (예정: 일 매출 집계)
```

## 실행 방법

**필요한 것:** JDK 21, Docker Desktop

```bash
# 1. 예시 파일에서 환경변수 파일 생성 (필요하면 값 수정)
cp .env.example .env

# 2. MySQL 실행
docker compose up -d
docker compose ps        # STATUS가 "healthy"가 될 때까지 대기

# 3. 애플리케이션 실행 (시작 시 Flyway가 마이그레이션 적용)
./gradlew bootRun
```

헬스 체크: `GET http://localhost:8080/api/health`

**Docker로 앱까지 한 번에 실행**

```bash
# .env에 APP_JWT_SECRET(32바이트 이상)이 들어 있어야 합니다 (.env.example 참고)
docker compose up -d --build
docker compose logs -f app   # "Started ...Application"이 보일 때까지 대기
curl http://localhost:8080/api/health
```

- 앱 이미지는 멀티스테이지 `Dockerfile`로 빌드합니다(빌드는 JDK 21, 실행은 JRE 21, 전용 사용자로 실행). 테스트는 이미지 빌드에서 건너뛰고 CI에서 실행합니다.
- `application-local.yml`은 저장소에 없으므로 컨테이너의 DB 접속 정보는 환경 변수로 넘깁니다.
- `APP_JWT_SECRET`이 없으면 compose가 시작되지 않습니다. 개발용 기본 키가 그대로 배포되는 것을 막기 위해서입니다.
- DB 포트는 `127.0.0.1`에만 열어 외부에서 직접 접속할 수 없습니다. `.dockerignore`로 `.env`와 `application-local.yml`이 이미지에 들어가지 않게 했습니다.

인증 흐름 예시 (가입 → 로그인 → 토큰으로 호출):

```bash
curl -X POST localhost:8080/api/members -H "Content-Type: application/json" \
  -d '{"email":"user@example.com","password":"password123","name":"Tester"}'

curl -X POST localhost:8080/api/auth/login -H "Content-Type: application/json" \
  -d '{"email":"user@example.com","password":"password123"}'
# 응답의 data.accessToken 값을 아래 <TOKEN>에 넣습니다

curl localhost:8080/api/cart -H "Authorization: Bearer <TOKEN>"
```

JWT 서명 키는 `application.yml`에 개발용 기본값이 있고, 운영에서는 환경 변수 `APP_JWT_SECRET`(32바이트 이상)으로 바꿔야 합니다.

참고 사항:

- 3306 포트를 이미 사용 중이면 `docker-compose.yml`의 호스트 포트를 바꾸고(예: `3307:3306`) `application-local.yml`의 JDBC URL도 맞추세요.
- Windows PowerShell에서는 위 curl 예시의 따옴표가 깨져 `Invalid input`이 나올 수 있습니다. Git Bash에서 실행하거나 PowerShell의 `Invoke-RestMethod`를 사용하세요.
- JDBC URL의 `allowPublicKeyRetrieval=true`, `useSSL=false`는 **로컬 개발 전용** 설정입니다.
- 애플리케이션은 `root`가 아니라 전용 DB 계정으로 접속합니다.
- 테스트(`./gradlew test`)는 Testcontainers가 임시 MySQL을 띄우므로 Docker가 실행 중이어야 하고, 위의 로컬 DB와는 별개입니다.

## API 목록

| 메서드 | 경로 | 설명 |
|---|---|---|
| POST | `/api/members` | 회원가입 |
| POST | `/api/products` | 상품 등록 (재고 함께 생성) |
| GET | `/api/products` | 상품 목록 (이름 검색, 페이징, 정렬) |
| GET / PUT | `/api/products/{id}` | 상품 상세 조회 / 수정 |
| DELETE | `/api/products/{id}` | 상품 숨김 처리(`HIDDEN`) |
| POST | `/api/cart` | 장바구니 담기 (같은 상품은 수량 합산) |
| GET | `/api/cart` | 장바구니 조회 |
| PATCH / DELETE | `/api/cart/{itemId}` | 수량 변경 / 항목 삭제 |
| POST | `/api/orders` | 상품을 지정해서 주문 |
| POST | `/api/orders/from-cart` | 장바구니 전체 주문 (성공 시 장바구니 비움) |
| GET | `/api/orders` | 내 주문 목록 (페이징, 최신순) |
| GET | `/api/orders/{orderNumber}` | 내 주문 상세 |
| POST | `/api/orders/{orderNumber}/cancel` | 주문 취소 (`PENDING`, `PAID`만 가능, 재고 복원, 결제 완료 주문은 환불) |
| POST | `/api/orders/{orderNumber}/payments` | 결제 (`Idempotency-Key` 헤더 필수, 같은 키는 처음 결과를 그대로 반환) |
| POST | `/api/admin/orders/{orderNumber}/ship` | 출고 (관리자, 주문 `SHIPPED` + 배송 `SHIPPING`) |
| POST | `/api/admin/orders/{orderNumber}/deliver` | 배송 완료 (관리자, 주문과 배송 `DELIVERED`) |
| POST | `/api/auth/login` | 로그인 (이메일·비밀번호 → Bearer 액세스 토큰, 유효 시간 1시간) |
| GET | `/api/health` | 헬스 체크 |

가입(`POST /api/members`), 로그인, 헬스 체크, 상품 조회(GET)를 뺀 모든 API는 `Authorization: Bearer <토큰>` 헤더가 필요합니다. `/api/admin/**`와 상품 등록·수정·숨김은 `ADMIN`만 호출할 수 있습니다. 토큰이 없거나 잘못됐으면 `401`, 권한이 부족하면 `403`입니다.

## 로드맵

- [x] 프로젝트 세팅, Docker Compose MySQL, Flyway 기본 구성 (`member` 테이블)
- [x] 공통 코드: `ApiResponse`, `ErrorCode`, `BusinessException`, 전역 예외 처리, `BaseTimeEntity`
- [x] 주문 상태 전이와 ERD 설계
- [x] Flyway `V2`: product, stock, cart, orders, order_item, payment, delivery 테이블
- [x] 회원가입, 상품 CRUD, 검색·페이징
- [x] 장바구니, 가격 스냅샷을 적용한 주문 생성·조회
- [x] 동시성 제어를 적용한 재고 차감(조건부 UPDATE vs 비관적 락)과 동시 주문 테스트
- [x] 주문 취소와 재고 복원, 동시 취소 테스트
- [x] 멱등성 키를 적용한 모의 결제, 취소 시 환불, 배송 상태 전이
- [x] 주문 목록 N+1 해결, JWT 인증·권한과 접근 제어 테스트
- [x] GitHub Actions CI
- [x] 미결제 주문 자동 취소 (스케줄러)
- [ ] 최종 문서화, 화면 캡처, 트러블슈팅 정리
- [ ] (예정) 일 매출 집계 배치와 측정 결과를 포함한 SQL 튜닝
- [x] Dockerfile, Docker Compose로 앱과 DB 실행
- [x] AWS EC2 배포 (Docker Compose, 수동 배포)

## 개발 일지

### 1일차: 환경 세팅과 설계

**완료한 일**

- Spring Boot 프로젝트(Java 21, Gradle, Web, JPA, Validation, MySQL, Lombok, Flyway)를 생성하고 기존 GitHub 저장소에 연결했습니다.
- Docker Compose로 MySQL 8을 구성했습니다 (healthcheck, utf8mb4, `Asia/Seoul` 타임존, 네임드 볼륨). 접속 정보는 커밋하지 않는 `.env`에 둡니다.
- Spring 프로파일(`local`)을 구성하고 `ddl-auto: validate`로 설정했습니다. 스키마는 Flyway가 만들고 JPA는 검증만 합니다.
- `member` 테이블이 담긴 `V1__init.sql`을 작성하고, 앱 시작 시 Flyway가 적용하는 것을 확인했습니다.
- 공통 계층을 구현했습니다: `ApiResponse`, `ErrorCode`, `BusinessException`, `GlobalExceptionHandler`, JPA Auditing을 적용한 `BaseTimeEntity`. 임시 health/error 엔드포인트로 동작을 확인했습니다.
- Git 흐름을 진행했습니다: 기능 브랜치 → push → Pull Request → 머지.
- 주문 상태 전이와 ERD를 설계했습니다 (위 내용 참고).

**해결한 문제**

| 문제 | 원인 | 해결 |
|---|---|---|
| `ports are not available: 3306` | 다른 프로세스가 이미 3306 포트를 사용 중 | `netstat`으로 프로세스를 확인한 뒤 중지하거나 호스트 포트를 변경 |
| DBeaver에서 `Public Key Retrieval is not allowed` | MySQL 8의 기본 인증 방식 | `allowPublicKeyRetrieval=true` 설정 (로컬 전용) |

### 2일차: 회원가입, 상품·재고 CRUD, 검색·페이징

**완료한 일**

- 회원가입 API(`POST /api/members`)를 구현했습니다. BCrypt 암호화, 이메일 소문자 정규화, 중복 이메일 `409` 처리, 입력 검증(`400`)을 포함합니다. 전체 Spring Security 대신 `spring-security-crypto`만 추가해 JWT 도입 전에도 모든 API가 막히지 않게 했습니다.
- 상품·재고 엔티티와 CRUD API를 구현했습니다. 상품 등록 시 재고를 함께 생성하고, 삭제는 `HIDDEN` 처리로 대신합니다.
- 상품 목록의 이름 검색, 페이징, 정렬을 구현했습니다. 페이지 크기 상한(최대 100)을 설정하고, 재고는 `IN` 쿼리로 한 번에 조회합니다.
- 전역 예외 처리를 보강했습니다. 잘못된 요청 본문, 존재하지 않는 정렬 필드, 타입이 틀린 경로 변수, 필수 헤더·파라미터 누락은 400, 존재하지 않는 경로는 404, 지원하지 않는 메서드와 Content-Type은 405·415로 응답합니다.
- `MemberService`, `ProductService`에 Mockito 단위 테스트를 작성했습니다.
- 직접 호출로 확인했습니다: 정상 가입(`201`), 중복 이메일(`409`), 이메일 형식·비밀번호 길이 오류(`400`).

### 3일차: 장바구니, 주문 생성·조회

**완료한 일**

- 장바구니 API(`/api/cart`)를 구현했습니다. 담기(같은 상품은 수량 합산), 조회, 수량 변경, 삭제를 지원하고 본인 항목만 접근할 수 있습니다. 상품은 `IN` 쿼리 한 번으로 조회합니다.
- 주문 도메인(`Order`, `OrderItem`, `Delivery`)과 `OrderStatus` 상태 전이를 구현했습니다. 상태 전이 25가지 조합을 파라미터 테스트로 모두 검증합니다.
- 주문 생성 API(`POST /api/orders`, `POST /api/orders/from-cart`)를 구현했습니다. 재고 차감, 상품 이름·가격 스냅샷, 배송지 스냅샷을 저장하고 실패하면 전부 롤백합니다.
- 주문번호를 `yyyyMMdd` + 무작위 숫자 7자리로 만들고, 중복 확인과 재시도를 넣었습니다.
- 주문 조회 API(상세는 주문번호 기준, 목록은 페이징·최신순)를 구현했습니다. 남의 주문과 없는 번호는 모두 `404`입니다.
- 단위 테스트를 작성했습니다: `CartServiceTest`, `OrderStatusTest`, `OrderTest`, `OrderItemTest`, `StockTest`, `OrderNumberGeneratorTest`, `OrderServiceTest`, `OrderQueryServiceTest`.
- 직접 호출로 확인했습니다: 장바구니 합산·변경·삭제, 직접 주문과 장바구니 주문, 숨김 상품이 섞인 주문의 `409`와 재고 롤백, 남의 장바구니 항목·주문 접근 `404`.

**알려진 한계 (의도)**

- 재고 차감에 락이 없어 동시 주문에서 초과 판매가 가능합니다. → 4일차에 재현하고 해결했습니다.
- 주문 목록 조회는 N+1 이슈가 있습니다. → 6일차에 `@BatchSize`로 해결했습니다.
- `X-Member-Id` 헤더는 임시 방식입니다. (6일차에 JWT로 교체해 해결)

**해결한 문제**

| 문제 | 원인 | 해결 |
|---|---|---|
| Mockito `UnnecessaryStubbingException` | 앞선 검증이 먼저 실패해 쓰이지 않는 스터빙이 남음 | 해당 테스트에서 불필요한 스터빙을 제거 |
| 자정 근처에 주문번호 날짜와 주문 시각이 어긋날 수 있음 | 두 곳에서 각각 현재 시각을 호출 | 시각을 한 번만 읽어 인자로 전달하도록 변경 |

### 4일차: 동시성 제어와 주문 취소

**완료한 일**

- 동시 주문 테스트로 초과 판매를 재현했습니다. Testcontainers의 실제 MySQL에서, 스레드마다 별도 트랜잭션으로 요청을 동시에 출발시킵니다(테스트 메서드에는 `@Transactional`을 붙이지 않음).
- 같은 문제를 두 가지 방식으로 해결하고 비교했습니다: ① 비관적 락(`SELECT ... FOR UPDATE`), ② 조건부 UPDATE. 재고는 단순 카운터라 ②로 확정하고, 쓰지 않게 된 락 조회와 `Stock.decrease/increase`는 제거했습니다.
- 주문 취소 API(`POST /api/orders/{orderNumber}/cancel`)를 구현했습니다. 상태를 `CANCELED`로 바꾸고 주문 수량만큼 재고를 되돌리며, 둘은 한 트랜잭션입니다. 배송 중이거나 이미 취소된 주문은 `409`, 남의 주문은 `404`입니다.
- 같은 주문을 동시에 취소해도 재고가 한 번만 복원되는지, 상품 순서가 반대인 주문을 동시에 취소해도 데드락이 없는지 테스트로 검증했습니다.
- 테스트: `StockConcurrencyTest`(동시 주문 2개), `OrderCancelConcurrencyTest`(동시 취소 2개), `OrderServiceCancelTest`(단위, 이 시점에는 6개였고 5일차에 환불 케이스가 더해져 현재 9개), 기존 `OrderServiceTest`는 조건부 UPDATE에 맞춰 수정했습니다.

**초과 판매 재현과 해결 결과** (재고 10개, 요청 50개 기준 측정)

| 방식 | 성공 | 최종 재고 | 소요 시간(3회) | 비고 |
|---|---|---|---|---|
| 락 없음 (재현) | 50 | 5 | - | 재고 10개인데 50건 성공, 주문 수량 합 50 (3회 모두 같음) |
| 비관적 락 | 10 | 0 | 583 / 543 / 512 ms | 정합성 보장 |
| 조건부 UPDATE | 10 | 0 | 440 / 433 / 657 ms | 정합성 보장, **채택** |

최종 테스트는 이슈 요구에 맞춰 **요청 100개, 재고 10개**로 돌립니다. 결과는 성공 10, 재고 부족 90, 예상 밖 실패 0, 최종 재고 0, 주문된 수량 합 10(590ms)입니다. 위 비교 측정은 요청 50개 기준입니다.

소요 시간은 요청이 적고 컨테이너 기동 편차도 있어 두 방식을 구분할 만큼 차이가 나지 않았습니다. 차이는 속도보다 구조에서 납니다.

| 구분 | 비관적 락 | 조건부 UPDATE |
|---|---|---|
| 동작 | 재고 행을 `FOR UPDATE`로 읽고, 애플리케이션에서 판단한 뒤 변경 | `UPDATE ... WHERE quantity >= :n` 한 문장으로 판단과 차감 |
| 차감 쿼리 | 잠금 조회 1번 + 변경 감지 UPDATE | 항목당 UPDATE 1번 |
| 잠금 시점 | 조회할 때 | UPDATE 실행할 때 (둘 다 InnoDB 행 잠금이고 커밋까지 유지) |
| 재고 부족 판단 | `Stock.decrease` (엔티티) | 갱신된 행 수 0 |
| 데드락 | 여러 상품 주문에서 행을 같은 순서로 잠가야 함 | 여러 상품 주문에서 행을 같은 순서로 갱신해야 함 |
| 알맞은 경우 | 읽은 값으로 복잡한 판단이 이어질 때 (예: 회원별 구매 한도) | 단순 증감 카운터 |

두 방식 모두 여러 상품을 한 주문에서 갱신하므로 상품 ID 순서로 처리해야 데드락을 피합니다. 이 때문에 상품 ID 정렬은 조건부 UPDATE로 바꾼 뒤에도 유지합니다.

**주문 취소 동시성 결과**

| 시나리오 | 결과 |
|---|---|
| 같은 주문을 20개 요청이 동시에 취소 (주문 수량 3, 재고 7) | 성공 1, 거절 19, 최종 재고 10 (재고 한 번만 복원, 85ms) |
| 상품 순서가 반대인 주문 20건을 동시에 취소 | 20건 모두 성공, 데드락 없음, 재고 0 → 20 (395ms) |
| 직접 호출 | 취소 `200`, 같은 주문 재취소 `409`, 다른 회원 취소 `404` |

**알려진 한계 (의도)**

- 결제 API가 아직 없어 `PAID` 주문을 취소해도 환불 처리는 하지 않았습니다. (5일차에 결제와 환불을 구현해 해결)
- 취소 시 배송(`delivery`) 상태는 바꾸지 않습니다. 취소는 출고 전에만 가능하므로 배송은 `READY`로 남습니다.
- 락 대기 시간 제한은 MySQL 기본값(`innodb_lock_wait_timeout`)을 그대로 씁니다.

**해결한 문제**

| 문제 | 원인 | 해결 |
|---|---|---|
| 벌크 UPDATE 후 `updated_at`이 갱신되지 않음 | JPQL 벌크 쿼리는 엔티티 라이프사이클을 거치지 않아 JPA Auditing이 동작하지 않음 | 쿼리에 `s.updatedAt = :now`를 직접 넣음 |
| 같은 주문을 동시에 취소하면 재고가 두 번 복원될 수 있음 | 두 요청이 모두 취소 전 상태를 읽고 진행 | 주문 행을 `FOR UPDATE`로 읽어 직렬화, 늦게 온 요청은 `CANCELED`를 읽고 `409` |

**다음 작업 (5일차):** 멱등성 키를 적용한 모의 결제, 결제 완료 주문 취소 시 환불 연결, 배송 상태 전이.

### 5일차: 모의 결제와 멱등성, 환불, 배송 상태 전이

**완료한 일**

- 결제 도메인(`Payment`, `PaymentStatus`)과 PG 인터페이스(`PgClient`), 모의 구현(`MockPgClient`)을 만들었습니다. 결제 상태는 `APPROVED`, `FAILED`, `REFUNDED`이고 전이는 `FAILED → APPROVED/FAILED`(재시도), `APPROVED → REFUNDED`만 허용합니다.
- 결제 API(`POST /api/orders/{orderNumber}/payments`)를 `Idempotency-Key` 헤더로 구현했습니다. 같은 키는 처음 결과를 돌려주고, 같은 키로 다른 주문은 `409`, 결제 실패는 `FAILED`로 남기고 새 키로 재시도할 수 있습니다.
- 결제 완료 주문을 취소하면 PG 환불과 결제 `REFUNDED`까지 한 트랜잭션으로 처리합니다. 환불이 거절되면 모두 롤백됩니다.
- 관리자용 출고·배송 완료 API(`/api/admin/orders/{orderNumber}/ship`, `/deliver`)를 구현했습니다. 주문과 배송 상태를 같은 트랜잭션에서 함께 바꾸고, 출고된 주문의 취소는 `409`입니다.
- 테스트: `PaymentTest`, `MockPgClientTest`, `PaymentServiceTest`(단위), `PaymentIntegrationTest`, `RefundIntegrationTest`, `FulfillmentIntegrationTest`(Testcontainers), `OrderServiceCancelTest`, `DeliveryTest`, `OrderFulfillmentServiceTest`.

**동시성·정합성 검증 결과**

| 시나리오 | 결과 |
|---|---|
| 같은 키로 20요청 동시 결제 | 응답 20개 모두 같은 결제, 결제 행 1개, PG 호출 1회 |
| 서로 다른 키 20개로 같은 주문 동시 결제 | 성공 1, 주문 상태 거절 19, 결제 행 1개, PG 호출 1회 |
| 첫 결제 실패 → 같은 키 재요청 → 새 키 재시도 | `FAILED` → `FAILED`(PG 호출 없음) → `APPROVED`, 결제 행 1개 재사용 |
| 결제 완료 주문 취소 | 주문 `CANCELED`, 결제 `REFUNDED`, 재고 97 → 100 |
| PG가 환불 거절 | `REFUND_FAILED`, 주문 `PAID`·결제 `APPROVED`·재고 97 그대로 (롤백) |
| 결제 완료 주문을 20요청 동시 취소 | 성공 1, 거절 19, 환불 1회, 재고 한 번만 복원 |
| 같은 주문에 출고 10건과 취소 10건 동시 | 하나만 성공. 이번 실행은 출고 성공으로 주문 `SHIPPED`, 배송 `SHIPPING`, 결제 `APPROVED`, 재고 97 (취소가 이기면 `CANCELED`, `READY`, `REFUNDED`, 100) |

**알려진 한계 (의도)**

- 모의 PG를 같은 프로세스에서 호출하므로 결제를 한 트랜잭션에서 처리하고, 그동안 주문 행 락을 잡고 있습니다. 실제 PG를 붙이면 외부 호출을 트랜잭션 밖으로 빼고 "처리 중" 상태를 두어야 합니다.
- 실패 후 새 키로 재시도하면 결제 행의 키가 새 키로 바뀌어, 이전 키로 다시 요청하면 새 요청으로 처리됩니다. 키 이력은 남기지 않습니다(향후 과제의 결제 이력 1:N과 같은 맥락).
- 환불 호출이 성공한 직후 DB 커밋이 실패하면 PG와 DB가 어긋날 수 있습니다. 환불을 마지막에 부르는 것으로 그 창을 줄였지만 없애지는 못합니다.
- `/api/admin/**`는 이 시점에는 인증이 없었고, 6일차에 JWT와 ADMIN 권한을 적용했습니다.

**해결한 문제**

| 문제 | 원인 | 해결 |
|---|---|---|
| 같은 키 동시 요청에서 PG가 여러 번 호출될 수 있음 | 두 요청이 모두 "처음 보는 키"로 판단하고 진행 | 주문 행을 `FOR UPDATE`로 먼저 잠가 요청을 한 줄로 세움 |
| 환불 뒤 DB 단계가 실패하면 되돌릴 수 없음 | PG 호출은 트랜잭션 롤백 대상이 아님 | DB에서 실패할 수 있는 재고 복원을 먼저 하고 PG 환불은 마지막에 호출 |

### 6일차: 주문 목록 N+1 해결, JWT 인증

**완료한 일**

- 주문 목록 조회의 N+1을 `@BatchSize(size = 100)`으로 해결했습니다. Hibernate 통계(`generate_statistics`)로 실행된 SQL 수를 세는 테스트(`OrderListQueryCountTest`)를 추가해, 주문 25건 기준으로 전후를 측정했습니다.

| 페이지 크기 | 수정 전 | 수정 후 |
|---|---|---|
| 5 | 7개 | 3개 |
| 10 | 12개 | 3개 |
| 20 | 22개 | 3개 |

수정 전에는 `2 + 페이지 크기`(목록 1, 개수 1, 항목 N)로 늘어났고, 수정 후에는 페이지 크기와 무관하게 목록 1, 개수 1, 항목 1로 일정합니다. 한 페이지의 주문이 100건을 넘으면 항목 조회가 100건 단위로 나뉩니다.

- Spring Security와 Nimbus(`spring-boot-starter-oauth2-resource-server`)로 JWT 인증을 구현했습니다. 로그인(`POST /api/auth/login`)이 HS256으로 서명한 액세스 토큰(1시간)을 발급하고, 이후 요청은 서명과 만료 시간을 검증합니다.
- `X-Member-Id` 헤더를 없애고, 서명 검증이 끝난 토큰의 회원 ID(`sub`)를 `@LoginMember`로 컨트롤러에 주입합니다. 클라이언트가 헤더를 조작해 다른 회원 행세를 할 수 없습니다.
- 접근 규칙: 가입·로그인·헬스 체크·상품 조회는 공개, `/api/admin/**`와 상품 등록·수정·숨김은 `ADMIN`, 나머지는 로그인한 회원. 정의하지 않은 새 API는 기본적으로 인증이 필요합니다. 401과 403도 다른 API와 같은 `ApiResponse` 형식으로 응답합니다.
- 테스트: `JwtTokenServiceTest`, `AuthServiceTest`(단위), `AuthAccessIntegrationTest`(보안 필터 체인 + Testcontainers).

**인증 설계 결정**

- 토큰에는 회원 ID와 권한(`role`)만 담고 이메일, 이름 같은 개인정보는 넣지 않습니다.
- 이메일이 없을 때와 비밀번호가 틀렸을 때 같은 오류(`INVALID_CREDENTIALS`)를 돌려줘, 가입된 이메일인지 알아낼 수 없게 했습니다.
- 서명 키는 32바이트 이상이 아니면 애플리케이션이 시작되지 않습니다. 저장소의 기본 키는 개발용이고, 운영에서는 환경 변수 `APP_JWT_SECRET`으로 바꿔야 합니다.
- 관리자 계정을 만드는 API는 없습니다(가입은 항상 `USER`). 운영자가 DB에서 직접 올립니다.

```sql
UPDATE member SET role = 'ADMIN' WHERE email = 'admin@example.com';
```

**알려진 한계 (의도)**

- 액세스 토큰만 발급하므로 로그아웃이나 강제 만료가 없고, 만료(1시간)까지 유효합니다. 리프레시 토큰은 범위에서 뺐습니다.
- 로그인 시도 횟수 제한(rate limiting)이 없습니다.
- 회원이 없을 때는 비밀번호 해시 비교를 건너뛰어 응답 시간 차이가 생길 수 있습니다(타이밍 차이로 이메일 존재 여부를 추측할 수 있음).
- 토큰이 발급된 뒤 권한이 바뀌면 만료 전까지는 이전 권한이 유지됩니다.

### 7일차: GitHub Actions CI, 미결제 주문 자동 취소

**완료한 일**

- GitHub Actions 워크플로를 추가했습니다. `main`에 push하거나 `main`으로 PR을 올리면 JDK 21과 Gradle 캐시로 `./gradlew test`를 실행합니다. Testcontainers가 러너의 Docker로 MySQL을 띄우므로 동시성·통합 테스트도 같이 돕니다. 실패하면 테스트 리포트를 아티팩트로 남깁니다.
- 30분 넘게 결제되지 않은 주문을 5분마다 자동으로 취소하고 재고를 되돌리는 스케줄러를 구현했습니다. 사용자 취소와 재고 복원 코드(`restoreStock`)를 같이 씁니다.
- 테스트: `OrderExpirationServiceTest`(단위: 조회 조건, 실패 격리), `OrderExpirationIntegrationTest`(Testcontainers).

**검증 결과**

| 시나리오 | 결과 |
|---|---|
| 31분 지난 `PENDING` 주문 | `CANCELED`, 재고 복원 |
| 29분 지난 주문, 오래된 `PAID` 주문 | 그대로 유지 |
| 같은 주문을 두 번 실행 | 재고는 한 번만 복원 |
| 기한 지난 주문 3건, 한 번에 처리 한도 2건 | 첫 실행 2건, 다음 실행 1건 |
| 20개 주문에 결제와 자동 취소를 동시에 실행 | `PENDING`이 남지 않음, 승인 결제 수 = 결제된 주문 수, 취소된 주문의 재고만 복원 |

**알려진 한계 (의도)**

- 5분마다 확인하므로 기한(30분)을 최대 5분 넘겨서 취소될 수 있습니다.
- 조회 조건(`status`, `ordered_at`)에 전용 인덱스를 아직 만들지 않았습니다. SQL 튜닝 단계에서 측정과 함께 추가할 예정입니다.
- 어떤 주문이 계속 실패하면 대기열 앞에 남아 실행마다 다시 시도됩니다(경고 로그를 남김). 한 번에 100건을 처리하므로 다른 주문은 막히지 않습니다.
- Spring Batch가 아니라 `@Scheduled`를 썼습니다. 실행 이력 관리나 재시작이 필요한 대량 작업(일 매출 집계 등)이 생기면 Spring Batch를 검토합니다.

**다음 작업:** 문서 정리, 화면 캡처. 일 매출 집계 배치, SQL 튜닝, AWS EC2 배포는 일정상 뒤로 미뤘습니다.

### 8일차: Docker로 앱 실행

**완료한 일**

- 멀티스테이지 `Dockerfile`을 추가했습니다. 빌드 단계(JDK 21)에서 `bootJar`를 만들고, 실행 단계(JRE 21)에는 jar만 복사해 root가 아닌 사용자로 실행합니다.
- `docker-compose.yml`에 `app` 서비스를 추가했습니다. MySQL이 healthy가 된 뒤에 앱이 시작되고, DB 접속 정보와 `APP_JWT_SECRET`은 `.env`의 값을 환경 변수로 받습니다.
- 비밀값이 이미지에 들어가지 않도록 `.dockerignore`를 추가했고, MySQL 포트는 `127.0.0.1`에만 열도록 바꿨습니다.

**검증 결과**

- `docker compose up -d --build` 후 `GET /api/health`가 `{"success":true,"data":"UP"}`를 반환하는 것을 확인했습니다.
- 앱 로그에서 Flyway가 마이그레이션 2건을 검증하고, 기존 DB의 스키마(버전 2)가 최신 상태임을 확인했습니다. 앱은 컨테이너 안에서 `mysql` 서비스 이름으로 DB에 접속합니다.

**알려진 한계 (의도)**

- 이미지 빌드에서는 테스트를 건너뜁니다. 테스트는 GitHub Actions CI에서 실행합니다.
- 앱 컨테이너에는 healthcheck를 두지 않았습니다. JRE 이미지에 `curl`이 없어 별도 도구가 필요하기 때문입니다.
- 이미지를 레지스트리에 올리거나 자동 배포하는 단계는 아직 없습니다.

**다음 작업:** AWS EC2 배포(#40)

### 9일차: AWS EC2 배포

**완료한 일**

- 서울 리전에 Ubuntu 24.04 LTS EC2(t3.micro, 메모리 1GB)를 만들고 키 페어(SSH 키 인증)로 접속했습니다.
- 보안 그룹은 SSH(22)와 앱 포트(8080)를 내 IP에서만 허용했고, MySQL 포트(3306)는 열지 않았습니다. DB 컨테이너는 `127.0.0.1`에만 바인딩됩니다.
- 메모리가 작아 Gradle 빌드가 중단되는 것을 막기 위해 2GB 스왑을 추가하고, Docker와 Docker Compose를 설치했습니다.
- 저장소를 clone한 뒤 서버에서 DB 비밀번호와 `APP_JWT_SECRET`을 새로 생성해 `.env`(권한 600)에 넣고 `docker compose up -d --build`로 실행했습니다. 로컬 개발용 값은 서버에 쓰지 않았습니다.

**검증 결과**

| 확인 항목 | 결과 |
|---|---|
| 컨테이너 상태 | `shop-mysql` healthy, `shop-app` Up |
| 빈 DB에서의 Flyway | 마이그레이션 2건을 처음부터 적용 (`Successfully applied 2 migrations`) |
| 로컬 PC에서 EC2 공개 IP로 `GET /api/health` | `{"success":true,"data":"UP"}` |
| EC2에서 회원가입 → 로그인 → 토큰으로 `GET /api/cart` | 가입·로그인 성공, 빈 장바구니 응답 |
| 토큰 없이 `GET /api/cart` | `Authentication is required`로 거부 |

**알려진 한계 (의도)**

- HTTP만 사용합니다(TLS 없음). 앱 포트는 개발자 IP에서만 접근할 수 있고, IP가 바뀌면 보안 그룹 규칙을 고쳐야 합니다.
- 앱과 DB가 같은 서버의 컨테이너로 돌아갑니다. 별도 DB 서버(RDS)나 백업은 아직 없습니다.
- 배포는 서버에서 `git pull`과 `docker compose up -d --build`를 직접 실행하는 수동 방식입니다. 이미지 레지스트리와 자동 배포(CD)는 없습니다.
- 인스턴스를 중지했다가 다시 켜면 퍼블릭 IP가 바뀝니다(고정 IP 미사용).
- 데모 서버는 비용 때문에 상시 운영하지 않습니다. 검증이 끝나면 인스턴스를 중지하거나 종료하며, 같은 환경은 [서버 운영 가이드](docs/operations-guide.md)의 절차로 다시 만들 수 있습니다.

**운영 문서:** 접속, 배포, 점검, 장애 대응 예시를 정리한 [서버 운영 가이드](docs/operations-guide.md)([English](docs/operations-guide.en.md))와, 5분마다 앱·컨테이너·디스크·메모리를 확인해 로그를 남기는 점검 스크립트 `ops/healthcheck.sh`를 추가했습니다. 앱 컨테이너를 일부러 중지했을 때 `FAIL`이 기록되고, 복구 후 다음 주기에 `OK`로 돌아오는 것을 서버에서 확인했습니다.

**다음 작업:** 화면 캡처, 문서 정리

## 향후 과제

- 회원 탈퇴·휴면 상태와 개인정보 익명화
- 실제 PG 연동 (PG 클라이언트는 이미 인터페이스로 분리됨)
- 결제 시도 이력 관리: 주문과 결제를 1:N으로 바꿔 실패·재시도 내역을 모두 보관
- 트래픽이 매우 큰 경우를 위한 분산 락 또는 큐 기반 재고 예약
- ERP 연동: 결제 완료 주문을 판매오더 API로 전달 (예: SAP OData)
- 주문번호 자릿수 확대 또는 일별 시퀀스 도입 (하루 주문이 수천 건을 넘을 때 충돌 확률을 낮추기 위해)
