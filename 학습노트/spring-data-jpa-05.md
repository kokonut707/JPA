# Spring Data JPA 05. count, 네이티브 쿼리, 단일 결과, 리포지터리 상속

## 1. 예제 구성

```java
public interface UserRepository extends Repository<User, String> {
    void save(User u);

    long countByNameLike(String keyword);
    long count(Specification<User> spec);

    @Query(
            value = "select * from user u where u.create_date >= date_sub(now(), interval 1 day)",
            nativeQuery = true)
    List<User> findRecentUsers();

    @Query(
            value = "select max(create_date) from user",
            nativeQuery = true)
    LocalDateTime selectLastCreateDate();

    Optional<User> findByName(String name);
}
```

### 테스트 데이터 (`SpringDataJpa05Application`)
- `email1@email.com / 이름1` ~ `email20@email.com / 이름20` **20명** 저장
- 추가로 `email21@email.com / 이름20` 저장 → **이름이 `이름20`인 사용자가 2명**

## 2. count 메서드

### 2-1. 조건 count – `countBy...`
```java
long countByNameLike(String keyword);
```
```java
long count = userRepository.countByNameLike("이름1%");
```
- 규칙: **`countBy` + 프로퍼티명 + 조건 키워드** (`findBy`의 count 버전)
- 반환 타입은 `long`
- `이름1%` → 이름1, 이름10~이름19 → **11건**
- 데이터를 가져오지 않고 `select count(...)`만 실행하므로 `findBy...().size()`보다 **효율적**

### 2-2. Specification count
```java
long count(Specification<User> spec);
```
```java
long count2 = userRepository.count(UserSpecs.nameLike("이름"));   // name like '%이름%'
```
- spring-data-jpa-04의 `Specification`을 그대로 `count`에 전달
- `%이름%` → 21명 모두 해당 → **21건**

### 2-3. 전체 개수 (노트 보충)
```java
long count();       // 전체 개수 (예제에는 선언 없음)
```

## 3. 네이티브 쿼리

### `@Query(nativeQuery = true)`
```java
@Query(
        value = "select * from user u where u.create_date >= date_sub(now(), interval 1 day)",
        nativeQuery = true)
List<User> findRecentUsers();
```
- `@Query`에 **JPQL이 아니라 일반 SQL**을 쓴다. `nativeQuery = true`를 지정
- **테이블/컬럼 이름**(`user`, `create_date`)을 사용한다. (JPQL은 엔티티/필드명)
- `date_sub(now(), interval 1 day)`는 **MySQL 전용 함수** → DB에 종속된 쿼리

### 결과 타입

| 반환 | 예 |
|---|---|
| 엔티티 목록 | `List<User> findRecentUsers()` — 조회 컬럼이 엔티티와 맞으면 엔티티로 매핑 |
| 단일 값 | `LocalDateTime selectLastCreateDate()` — `select max(create_date) from user` |

```java
List<User> users = userRepository.findRecentUsers();
logger.info("max createDate: {}", userRepository.selectLastCreateDate());
```

### 언제 쓰나
- **DB 종속적인 쿼리**가 필요할 때 (특정 DB 함수, 힌트 등)
- **시퀀스 값 조회**처럼 JPQL로 표현할 수 없는 쿼리
- JPQL로 표현하기 어려운 **복잡한 쿼리** (Chapter 18의 "복잡한 조인/DBMS 최적화는 SQL")
- 단점: **DB를 바꾸면 쿼리를 고쳐야 한다.**

## 4. 단일 결과 조회

```java
Optional<User> findByName(String name);
```
```java
Optional<User> user1 = userRepository.findByName("이름1");   // 1건 → 값 있음
Optional<User> user0 = userRepository.findByName("이름0");   // 0건 → Optional.empty()

user1.ifPresentOrElse(u -> logger.info("이름1: {}", u), () -> logger.info("이름1: 없음"));
user0.ifPresentOrElse(u -> logger.info("이름0: {}", u), () -> logger.info("이름0: 없음"));
```

| 결과 건수 | `Optional<User>` 반환 시 |
|---|---|
| 0건 | `Optional.empty()` |
| 1건 | 값이 있는 `Optional` |
| **2건 이상** | **예외 발생** |

```java
// 이름이 '이름20'인 데이터가 두 개 존재하므로 익셉션
// Optional<User> user20 = userRepository.findByName("이름20");
```
- 반환 타입을 리스트가 아니라 **엔티티(`User`) 또는 `Optional<User>`** 로 지정하면 **단일 결과**를 기대한다.
- 결과가 **둘 이상이면 예외**가 난다. (보통 Spring의 `IncorrectResultSizeDataAccessException`)
- 그래서 **유일성이 보장되는 조건**(식별자, 유니크 컬럼)에만 단일 반환을 쓴다. 중복 가능성이 있으면 `List` 반환
- 엔티티를 직접 반환(`User findByName`)하면 0건일 때 `null`

## 5. 리포지터리 인터페이스 상속

### 상속 계층
```
Repository<T, ID>                      (아무 메서드도 없는 마커 인터페이스)
  └ CrudRepository<T, ID>             save, findById, delete, count ...
      └ PagingAndSortingRepository    findAll(Sort), findAll(Pageable)
          └ JpaRepository<T, ID>      flush, saveAll, findAll 등 JPA 전용 메서드
```

| 방식 | 특징 |
|---|---|
| **`Repository` 직접 상속** (예제) | **필요한 메서드만 선언**해서 사용 |
| `JpaRepository` 등 하위 상속 | 기본 메서드(`save`, `findAll`, `deleteAll` 등)가 **한꺼번에 제공**되어 편하지만, 쓰지 않는 메서드까지 노출 |

- 강의에서는 **필요한 메서드만 선언하는 방식을 선호**한다고 한다.
  - 리포지터리가 **외부에 노출하는 기능이 명확**해진다. (예: 삭제를 막고 싶으면 선언하지 않으면 됨)
  - 의도하지 않은 메서드(`deleteAll()` 등)가 호출되는 실수를 방지
- 단, 직접 선언한 메서드는 `save`, `findById`, `count(Specification)`처럼 **기본 제공 메서드의 시그니처와 맞아야** 구현이 연결된다.

## 6. 다양한 기술의 혼합 사용

- Spring Data JPA는 편리하지만 **모든 상황을 JPA로만 해결하려 하지 않는다.**
- 예제에서도 테이블 초기화(`truncate`)는 **`JdbcTemplate`** 으로 처리했다.
```java
jdbcTemplate.update("truncate table user");
```

| 상황 | 적합한 기술 |
|---|---|
| 엔티티 단위 CRUD, 변경 감지 | **Spring Data JPA** (`findById`, `save`, 변경 감지) |
| 간단한 조건 조회 | `findBy...` 메서드 이름 규칙 |
| 조건이 복잡/동적 | `@Query`, **Specification**, Querydsl |
| DB 종속 쿼리, 복잡한 조회/통계 | **네이티브 쿼리**, **JdbcTemplate**, **MyBatis** |
| 대량 변경/초기화 | JdbcTemplate (JPA를 거치지 않음) |

- Chapter 11의 **CQRS**와 같은 방향: **변경은 JPA(도메인 모델), 조회는 상황에 맞는 기술**을 혼합

## 7. Spring Data JPA 시리즈 정리

| 편 | 핵심 |
|---|---|
| 01 | 시작: 5단계, `Repository` 인터페이스, `@Transactional`, 변경 감지 |
| 02 | 기본 메서드(`findById`/`save`/`delete`), `Persistable`, `findBy` 규칙 |
| 03 | 정렬(`OrderBy`/`Sort`), 페이징(`Pageable`/`Page`), `@Query` |
| 04 | `Specification`으로 동적 조건 조합 (`and`/`or`, `where(null)`, `SpecBuilder`) |
| 05 | `count`, 네이티브 쿼리, 단일 결과, 리포지터리 상속, 기술 혼합 |

## 8. 정리

| 기능 | 방법 | 주의 |
|---|---|---|
| 개수 조회 | `countBy...`, `count(Specification)` | 반환 `long` |
| 네이티브 쿼리 | `@Query(value = "SQL", nativeQuery = true)` | **DB 종속** |
| 단일 결과 | `Optional<T>` / `T` 반환 | **2건 이상이면 예외** |
| 리포지터리 상속 | `Repository` 직접 상속 + 필요한 메서드만 선언 | `JpaRepository`는 편리하지만 불필요한 메서드 노출 |
| 전략 | JPA + `JdbcTemplate`/MyBatis **혼합** | JPA로만 해결하려 하지 않음 |
