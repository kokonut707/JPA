# Chapter 18. JPQL (Java Persistence Query Language)

## 1. JPQL이란?

- JPA에서 사용하는 **객체 지향 쿼리 언어**
- **문법은 SQL과 매우 유사**하지만, **테이블/컬럼이 아니라 엔티티와 그 속성(필드)** 을 대상으로 쿼리를 작성한다.
- 실행 시 JPA 구현체(Hibernate)가 DB 방언에 맞는 **SQL로 변환**해서 실행한다.

| 구분 | SQL | JPQL |
|---|---|---|
| 대상 | 테이블, 컬럼 | **엔티티, 필드** |
| 예 | `select * from review where hotel_id = ?` | `select r from Review r where r.hotelId = :hotelId` |
| 이름 | `review`, `hotel_id` | `Review`(엔티티 이름), `hotelId`(필드명) |

## 2. 예제 구성

### 테이블 / 엔티티
```sql
create table jpabegin.review (
  review_id integer not null auto_increment,
  hotel_id varchar(50) not null,
  mark integer,
  writer_name varchar(20),
  `comment` text,
  created datetime
) engine innodb character set utf8mb4;
```
```java
@Entity
public class Review {
    @Id
    @Column(name = "review_id")
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "hotel_id")
    private String hotelId;
    private int mark;
    @Column(name = "writer_name")
    private String writerName;
    private String comment;
    private LocalDateTime created;
    ...
}
```
- Chapter 5의 `Review`와 같은 구조 (`hotelId`를 **ID 값으로 참조**, 연관 매핑 없음)

## 3. 기본 사용법 – `MainJpql`

```java
TypedQuery<Review> query = em.createQuery(
        "select r from Review r where r.hotelId = :hotelId order by r.id desc",
        Review.class);
query.setParameter("hotelId", "H-001");
query.setFirstResult(8);   // 0부터 시작
query.setMaxResults(4);
List<Review> reviews = query.getResultList();
reviews.forEach(r -> logger.info("Review: {}", r.getId()));
```

### 순서
1. `em.createQuery(JPQL, 결과타입.class)` → **`TypedQuery<T>`** 생성
2. `setParameter()`로 파라미터 바인딩
3. (선택) 페이징 설정
4. `getResultList()`로 실행 → `List<T>`

### JPQL 구성 요소

| 부분 | 의미 |
|---|---|
| `select r` | 조회 대상: 엔티티 `r` 전체 |
| `from Review r` | **엔티티 이름** `Review`에 별칭 `r` (테이블명 아님) |
| `where r.hotelId = :hotelId` | **필드명** `hotelId`로 조건 (컬럼명 `hotel_id` 아님) |
| `order by r.id desc` | 정렬 |

- 별칭(`r`)은 **필수**이고, 필드 접근은 `별칭.필드명`
- 엔티티 이름은 기본적으로 클래스 단순 이름 (`@Entity(name=...)`으로 변경 가능, Chapter 4)
- 조회된 엔티티는 **영속 상태**라서 변경 감지 대상이 된다. (Chapter 12)
- 쿼리 실행 직전에 **자동 flush**가 일어난다. (Chapter 2)

### 결과 조회 메서드

| 메서드 | 설명 |
|---|---|
| `getResultList()` | 결과 목록 (없으면 빈 리스트) |
| `getSingleResult()` | 결과가 정확히 1건일 때 (노트 보충: 없으면 `NoResultException`, 2건 이상이면 `NonUniqueResultException`) |

## 4. 파라미터 바인딩

값을 쿼리 문자열에 직접 이어 붙이지 않고 **파라미터로 바인딩**한다. (SQL 인젝션 방지, 쿼리 재사용)

### 이름 기반 (`:`) — 예제 사용
```java
em.createQuery("select r from Review r where r.hotelId = :hotelId", Review.class)
  .setParameter("hotelId", "H-001");
```

### 위치 기반 (`?`)
```java
em.createQuery("select r from Review r where r.hotelId = ?1 and r.mark >= ?2", Review.class)
  .setParameter(1, "H-001")
  .setParameter(2, 3);
```
- JPQL의 위치 기반 파라미터는 `?` 뒤에 **번호**를 붙인다 (`?1`, `?2`) — 노트 보충 (예제 코드에는 이름 기반만 있음)
- 파라미터가 많아지면 **이름 기반**이 읽기 쉽고 실수가 적다.

## 5. 정렬과 페이징

### 정렬
```
order by r.id desc
order by r.hotelId asc, r.id desc      -- 여러 기준
```

### 페이징
```java
query.setFirstResult(8);   // 시작 위치 (0부터 시작)
query.setMaxResults(4);    // 가져올 최대 개수
```
- `setFirstResult(n)` : 앞에서 **n건을 건너뛰고** 시작 (offset)
- `setMaxResults(m)` : 최대 **m건**만 조회 (limit)
- MySQL에서는 `limit ?, ?` 형태의 SQL로 변환된다. (DB가 바뀌어도 JPQL은 그대로, 방언이 알아서 변환)
- 페이징은 반드시 **`order by`와 함께** 써야 결과 순서가 일정하다.
- 페이지 번호로 변환: `setFirstResult((page - 1) * size)`, `setMaxResults(size)`

### 예제 결과 확인
- `initData()`에서 `H-001` 리뷰를 **8건**(id 1~8) 저장
- `id desc` 정렬 후 `setFirstResult(8)` → **앞의 8건을 건너뛰므로 남는 행이 없어 결과가 0건**이다.
- 앞쪽 데이터를 보려면 예: `setFirstResult(4)`, `setMaxResults(4)` → id 4, 3, 2, 1

## 6. 그 외 기능 (노트 보충)

예제 코드에는 없지만 JPQL에서 자주 쓰는 기능들.

### 비교 / 조건 연산자

| 연산자 | 예 |
|---|---|
| `=`, `<>`, `>`, `>=`, `<`, `<=` | `r.mark >= 3` |
| `between` | `r.mark between 3 and 5` |
| `like` | `r.writerName like '작성자%'` |
| `in` | `r.hotelId in ('H-001', 'H-002')` |
| `is null` / `is not null` | `r.comment is null` |
| `and`, `or`, `not` | `r.mark >= 3 and r.hotelId = :id` |

### 집합 함수
```java
Long count = em.createQuery(
        "select count(r) from Review r where r.hotelId = :hotelId", Long.class)
    .setParameter("hotelId", "H-001")
    .getSingleResult();

Integer max = em.createQuery("select max(r.mark) from Review r", Integer.class)
    .getSingleResult();
```
- 지원 함수: `count`, `sum`, `avg`, `max`, `min`
- `group by`, `having`도 사용 가능
- `count`의 결과 타입은 `Long`

## 7. 주의사항 – JPQL이 항상 정답은 아니다

모든 작업을 JPQL로 해결하려 하지 않는다. 다음 경우에는 **일반 SQL(네이티브 쿼리, JDBC, 별도 쿼리 도구)** 이 더 효율적일 수 있다.

| 경우 | 이유 |
|---|---|
| **복잡한 조인** | 엔티티 기준으로 표현하기 어렵거나 쿼리가 비효율적으로 생성될 수 있음 |
| **레거시 테이블 조회** | 엔티티로 매핑하기 어려운 구조 |
| **특정 DBMS 최적화** | DB 전용 기능·힌트·함수는 JPQL(표준)로 표현 불가 |

- 조회 전용 화면은 Chapter 11의 **CQRS**처럼 조회 모델을 분리하는 방안을 함께 고려한다.
- JPQL로 **조건이 동적으로 바뀌는 쿼리**를 만들면 문자열 조합이 지저분해진다 → Chapter 19의 Criteria 참고

## 8. 정리

| 항목 | 내용 |
|---|---|
| JPQL | 엔티티/필드 대상의 객체 지향 쿼리 언어 (SQL과 유사) |
| 실행 | `em.createQuery(jpql, 결과타입)` → `TypedQuery` → `getResultList()` |
| 바인딩 | 이름 기반 `:name`, 위치 기반 `?1` + `setParameter()` |
| 페이징 | `setFirstResult`(0부터), `setMaxResults` |
| 기능 | `order by`, 비교 연산자, `count/max/min/sum/avg` |
| 결과 | 조회 엔티티는 영속 상태 |
| 한계 | 복잡한 조인, 레거시 테이블, DBMS 특화 최적화는 **SQL** 고려 |
