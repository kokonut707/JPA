# Spring Data JPA 02. 리포지터리 메서드 작성 기본 규칙

## 1. 예제 구성

```java
public interface UserRepository extends Repository<User, String> {
    Optional<User> findById(String email);
    User save(User user);
    void delete(User user);
    List<User> findByNameLike(String keyword);
}
```
- `Repository<User, String>`를 상속하고, **필요한 메서드만 선언**
- 메서드 **이름 규칙**에 따라 Spring Data JPA가 쿼리를 만든다.

## 2. 엔티티 조회 – `findById`

```java
Optional<User> findById(String email);
```
- 식별자로 엔티티를 조회
- 반환 타입
  - **`Optional<User>`** : 없으면 `Optional.empty()` (예제 방식)
  - `User` : 없으면 `null` (엔티티 자체를 반환하는 형태도 가능)
- 실행 예
```java
Optional<User> userOpt = userRepository.findById("email2@email.com");
userOpt.ifPresent(user -> {
    logger.info("user found: {}, {}, {}", user.getEmail(), user.getName(), user.getCreateDate());
});
```
- `null` 검사 실수를 줄이기 위해 **`Optional`을 권장**하는 편

## 3. 엔티티 삭제 – `delete` / `deleteById`

```java
void delete(User user);
```
```java
userOpt.ifPresent(user -> {
    userRepository.delete(user);      // 엔티티 객체로 삭제
});
```
- `delete(엔티티)` : 엔티티 객체를 넘겨 삭제
- `deleteById(ID)` : 식별자로 삭제 (노트 보충: 예제 코드에는 `delete`만 선언되어 있고, `deleteById`는 강의에서 소개되는 같은 규칙의 메서드)
```java
void deleteById(String email);
```

## 4. 엔티티 저장 – `save`와 SELECT 문제

```java
User save(User user);
```
```java
User user1 = new User("email1@email.com", "이름1", LocalDateTime.now());
userRepository.save(user1);
```

### `save()` 내부 동작
`save()`는 엔티티가 **새 것인지(isNew) 판단**해서 다르게 처리한다.

| 판단 | 호출 |
|---|---|
| 새 엔티티 | `em.persist(entity)` |
| 새 엔티티가 아님 | **`em.merge(entity)`** |

### 문제 – 직접 할당 식별자와 불필요한 SELECT
- 기본적으로 "새 엔티티" 판단은 **식별자 값이 비어 있는지(`null`)** 로 한다. (노트 보충)
- 이 예제의 `User`는 `email`을 **직접 할당**하므로 저장 전에도 식별자가 이미 있다. → "새 엔티티가 아님"으로 판단 → **`merge()`** 호출
- `merge()`는 DB에 해당 식별자의 행이 있는지 확인하려고 **먼저 SELECT**를 실행한다. (Chapter 3의 merge 설명 참고) 결국 **INSERT 전에 불필요한 SELECT**가 한 번 더 나간다.
- `IDENTITY` 같은 **자동 생성 식별자**라면 저장 전 식별자가 `null`이라 `persist`로 처리되어 이 문제가 없다. (Chapter 5)

## 5. 해결 – `Persistable` 인터페이스

엔티티가 `Persistable<ID>`를 구현하면 **"새 엔티티인지"를 엔티티 스스로 알려줄 수** 있다.

```java
import org.springframework.data.domain.Persistable;
import javax.persistence.*;

@Entity
@Table(name = "user")
public class User implements Persistable<String> {
    @Id
    private String email;
    private String name;

    @Column(name = "create_date")
    private LocalDateTime createDate;

    @Transient
    private boolean isNew = true;            // DB 컬럼이 아님

    protected User() {}

    public User(String email, String name, LocalDateTime createDate) { ... }

    @Override
    public String getId() {                  // 식별자 반환
        return email;
    }

    @Override
    public boolean isNew() {                 // 새 엔티티인지 여부
        return isNew;
    }

    @PostLoad
    @PrePersist
    void markNotNew() {                      // 로딩/저장 후에는 새 엔티티가 아님
        this.isNew = false;
    }
}
```

| 요소 | 역할 |
|---|---|
| `Persistable<String>` | `getId()`와 `isNew()`를 구현해야 하는 인터페이스 |
| `@Transient private boolean isNew = true` | 새로 `new` 한 객체는 기본 `true`. **컬럼으로 매핑하지 않음** |
| `isNew()` | `save()`가 이 값을 보고 `persist`/`merge` 선택 |
| `@PostLoad` | DB에서 **조회해 로딩된 직후** → `isNew = false` |
| `@PrePersist` | **`persist` 직전** → `isNew = false` (저장 후에는 더 이상 새 엔티티가 아님) |

### 효과
- `new User(...)` 후 `save()` → `isNew() == true` → **`persist()`** → **SELECT 없이 INSERT만** 실행
- DB에서 조회한 `User`의 `save()` → `isNew() == false` → `merge()`
- 로그(`org.hibernate.SQL`)로 **저장 전 SELECT가 사라진 것**을 확인할 수 있다.

## 6. 특정 조건 조회 – `findBy` + 프로퍼티명

```java
List<User> findByNameLike(String keyword);
```
```java
List<User> users = userRepository.findByNameLike("이름%");
users.forEach(user -> {
    logger.info("user name like 이름%: {}, {}, {}", user.getEmail(), user.getName(), user.getCreateDate());
});
```
- 규칙: **`findBy` + 프로퍼티명(첫 글자 대문자) + 조건 키워드**
- `findByNameLike` → `select u from User u where u.name like ?`
- `Like`는 `%`를 **파라미터 값에 직접** 넣어야 한다. (`"이름%"`)
- 프로퍼티명은 **컬럼명이 아니라 엔티티 필드명** (`createDate` → `CreateDate`)

### 조건 조합 (예: `findByGradeAndName`)
```java
List<Hotel> findByGradeAndName(Grade grade, String name);
```
- `And`, `Or`로 여러 프로퍼티 조건을 연결, 파라미터는 **이름 순서대로** 전달

### 자주 쓰는 키워드 (노트 보충)

| 키워드 | 메서드 예 | JPQL 조건 |
|---|---|---|
| (없음) | `findByName(n)` | `name = ?` |
| `And` | `findByNameAndEmail(n, e)` | `name = ? and email = ?` |
| `Or` | `findByNameOrEmail(n, e)` | `name = ? or email = ?` |
| `Like` | `findByNameLike(k)` | `name like ?` |
| `Between` | `findByCreateDateBetween(a, b)` | `createDate between ? and ?` |
| `GreaterThan` / `LessThan` | `findByCreateDateGreaterThan(d)` | `createDate > ?` |
| `IsNull` | `findByNameIsNull()` | `name is null` |
| `In` | `findByNameIn(list)` | `name in (?)` |

## 7. 주의사항 – 메서드 이름이 길어질 때

```
findByNameAndEmailAndCreateDateGreaterThanAndGradeOrderByCreateDateDesc(...)   // 읽기 어려움
```
- 조건이 많아지면 메서드 이름이 **너무 길고 복잡**해진다.
- 이런 경우 선택지
  - **`@Query`**로 JPQL을 직접 작성 (→ spring-data-jpa-03)
  - **Querydsl**, **MyBatis** 등 다른 기술 검토
- 이름 규칙은 **간단한 조건**에만 사용한다.

## 8. 실행 흐름 – `SpringDataJpa02Application`
```java
jdbcTemplate.update("truncate table user");        // JdbcTemplate으로 초기화
userRepository.save(user1);                        // 저장 (SELECT 없이 INSERT)
userRepository.save(user2);
userRepository.findByNameLike("이름%");             // 이름 조건 조회 → 2건
userRepository.findById("email2@email.com")        // 식별자 조회
        .ifPresent(user -> userRepository.delete(user));   // 삭제
```
- 서비스 클래스 없이 `CommandLineRunner`에서 리포지터리를 직접 호출한다.
- 이 경우 `save`, `delete` 같은 **리포지터리 기본 메서드는 자체가 트랜잭션으로 실행**된다. (노트 보충)

## 9. 정리

| 기능 | 메서드 | 비고 |
|---|---|---|
| 식별자 조회 | `findById(id)` | `Optional<엔티티>` 또는 엔티티 |
| 삭제 | `delete(entity)`, `deleteById(id)` | |
| 저장 | `save(entity)` | 새 엔티티면 `persist`, 아니면 `merge` (SELECT 먼저) |
| 불필요한 SELECT 제거 | **`Persistable`** 구현 | 직접 할당 식별자일 때 유용 |
| 조건 조회 | `findBy프로퍼티명[조건]` | `findByName`, `findByGradeAndName` |
| 복잡해지면 | `@Query`, Querydsl, MyBatis | 메서드 이름을 억지로 늘리지 않음 |
