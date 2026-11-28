# Spring Data JPA 03. 정렬, 페이징, @Query

## 1. 예제 구성

- 엔티티는 spring-data-jpa-02의 `User`(`Persistable` 구현)를 그대로 사용
- `SpringDataJpa03Application`에서 `email1@email.com / 이름1` ~ `email20@email.com / 이름20` **20명**을 저장한 뒤 조회

```java
public interface UserRepository extends Repository<User, String> {
    Optional<User> findById(String email);
    User save(User user);
    void delete(User user);

    List<User> findByNameLike(String keyword);
    List<User> findByNameLikeOrderByNameDesc(String keyword);
    List<User> findByNameLikeOrderByNameAscEmailDesc(String keyword);
    List<User> findByNameLike(String keyword, Sort sort);
    List<User> findByNameLike(String keyword, Pageable pageable);
    Page<User> findByEmailLike(String keyword, Pageable pageable);

    @Query("select u from User u where u.createDate > :since order by u.createDate desc")
    List<User> findRecentUsers(@Param("since") LocalDateTime since);

    @Query("select u from User u where u.createDate > :since")
    List<User> findRecentUsers(@Param("since") LocalDateTime since, Sort sort);

    @Query("select u from User u where u.createDate > :since")
    Page<User> findRecentUsers(@Param("since") LocalDateTime since, Pageable pageable);
}
```

## 2. 정렬

### 2-1. 메서드 이름에 `OrderBy` 사용
```java
List<User> findByNameLikeOrderByNameDesc(String keyword);
List<User> findByNameLikeOrderByNameAscEmailDesc(String keyword);
```
- 규칙: **`OrderBy` + 프로퍼티명 + `Asc`/`Desc`**
- 정렬 기준이 여러 개면 **이어서 붙인다.** (`OrderByNameAscEmailDesc` → `name asc, email desc`)
- 조건 부분(`findByNameLike`)과 정렬 부분(`OrderBy...`)이 **정적으로 고정**된다.

```java
List<User> users = userRepository.findByNameLikeOrderByNameAscEmailDesc("이름%");   // 20건
```

### 2-2. `Sort` 객체를 파라미터로
```java
List<User> findByNameLike(String keyword, Sort sort);
```
```java
Sort sort1 = Sort.by(Sort.Order.asc("name"));
List<User> users1 = userRepository.findByNameLike("이름%", sort1);

Sort sort2 = Sort.by(Sort.Order.asc("name"), Sort.Order.desc("email"));
List<User> users2 = userRepository.findByNameLike("이름%", sort2);
```
- 호출하는 쪽에서 **정렬 기준을 동적으로** 정할 수 있다.
- `Sort.Order.asc("프로퍼티명")` / `Sort.Order.desc(...)`를 여러 개 넘기면 다중 정렬
- 정렬 대상은 **엔티티 필드명**(`name`, `email`)이다.
- 간단한 정렬은 `Sort.by("name")`처럼 프로퍼티명만 넘겨도 된다.

| 방식 | 정렬 결정 시점 | 적합한 경우 |
|---|---|---|
| 메서드 이름 `OrderBy` | 코드 작성 시 고정 | 항상 같은 정렬 |
| `Sort` 파라미터 | **호출 시 동적** | 화면에서 정렬 기준을 선택 |

## 3. 페이징

### 3-1. `Pageable`과 `PageRequest`
```java
List<User> findByNameLike(String keyword, Pageable pageable);
```
```java
Sort sort3 = Sort.by(Sort.Order.asc("name"), Sort.Order.desc("email"));
Pageable pageable = PageRequest.ofSize(10).withPage(1).withSort(sort3);
List<User> users3 = userRepository.findByNameLike("이름%", pageable);   // 10건
```
- `Pageable`: 페이징 정보를 담는 인터페이스, 구현체가 **`PageRequest`**
- `PageRequest.ofSize(10)` : 페이지 크기 10
- `.withPage(1)` : **페이지 번호 (0부터 시작)** → 1이면 **두 번째 페이지** (11~20번째 데이터)
- `.withSort(sort)` : 정렬 지정
- 같은 의미로 `PageRequest.of(page, size)` / `PageRequest.of(page, size, sort)`도 사용
- 파라미터에 `Pageable`을 받으면 `Sort`도 `Pageable` 안에 담아서 한 번에 전달할 수 있다.
- 반환 타입이 `List`이면 **해당 페이지 데이터만** 가져온다.

### 3-2. `Page` 타입 반환
```java
Page<User> findByEmailLike(String keyword, Pageable pageable);
```
```java
Pageable pageable2 = PageRequest.ofSize(10).withPage(0).withSort(sort3);
Page<User> page = userRepository.findByEmailLike("email%", pageable2);

long totalElements = page.getTotalElements();     // 전체 데이터 개수
int totalPages = page.getTotalPages();            // 전체 페이지 수
List<User> content = page.getContent();           // 현재 페이지의 데이터
int size = page.getSize();                        // 페이지 크기
int pageNumber = page.getNumber();                // 현재 페이지 번호 (0부터)
int numberOfElements = page.getNumberOfElements();// content의 개수
```
- 반환 타입을 `Page<T>`로 지정하면 데이터 목록 + **페이징에 필요한 정보**를 함께 받는다.

| 메서드 | 의미 | 예제 결과 (20명, size 10, page 0) |
|---|---|---|
| `getTotalElements()` | 전체 개수 | 20 |
| `getTotalPages()` | 전체 페이지 수 | 2 |
| `getContent()` | 현재 페이지 데이터 | 10건 |
| `getSize()` | 페이지 크기 | 10 |
| `getNumber()` | 현재 페이지 번호 | 0 |
| `getNumberOfElements()` | 현재 페이지 데이터 수 | 10 |

- `Page`를 반환하면 전체 개수를 구하기 위해 **데이터 조회 쿼리 외에 `count` 쿼리가 추가로 실행**된다. (노트 보충) 총 개수가 필요 없으면 `List` 반환이 가볍다.

### `List` vs `Page`

| 반환 타입 | 제공 | 쿼리 |
|---|---|---|
| `List<T>` | 현재 페이지 데이터 | 조회 쿼리 |
| `Page<T>` | 데이터 + 전체 개수/전체 페이지 수 등 | 조회 쿼리 + **count 쿼리** |

## 4. @Query – JPQL 직접 지정

### 필요한 이유
- 조건이 복잡해져 **메서드 이름이 너무 길어지면** 읽기 어렵다. → 메서드 이름은 짧게 짓고 **JPQL을 직접** 작성

```java
@Query("select u from User u where u.createDate > :since order by u.createDate desc")
List<User> findRecentUsers(@Param("since") LocalDateTime since);
```

| 요소 | 의미 |
|---|---|
| `@Query("JPQL")` | 이 메서드가 실행할 JPQL (Chapter 18) |
| `:since` | 이름 기반 파라미터 |
| `@Param("since")` | 메서드 파라미터를 `:since`에 **바인딩** |
| 메서드 이름 | 규칙과 무관 (`findRecentUsers`) |

- `@Query`를 쓰면 메서드 이름이 아니라 **JPQL이 쿼리를 결정**한다.

### @Query + 정렬/페이징
```java
@Query("select u from User u where u.createDate > :since")
List<User> findRecentUsers(@Param("since") LocalDateTime since, Sort sort);

@Query("select u from User u where u.createDate > :since")
Page<User> findRecentUsers(@Param("since") LocalDateTime since, Pageable pageable);
```
```java
userRepository.findRecentUsers(LocalDateTime.now().minusDays(1), Sort.by("name"));
userRepository.findRecentUsers(LocalDateTime.now().minusDays(1), PageRequest.ofSize(10).withPage(0));
```
- JPQL에는 `order by`를 쓰지 않고 **`Sort`/`Pageable` 파라미터**를 받으면, Spring Data JPA가 JPQL 뒤에 정렬/페이징을 적용한다.
- `@Query` 메서드도 **`Page` 반환**이 가능 (count 쿼리가 함께 실행)
- 같은 이름(`findRecentUsers`)으로 **파라미터 구성이 다른 메서드를 오버로딩**했다.

## 5. 정리

| 기능 | 방법 | 비고 |
|---|---|---|
| 정렬 (고정) | 메서드 이름 `OrderBy프로퍼티Asc/Desc` | 이어 붙여 다중 정렬 |
| 정렬 (동적) | `Sort` 파라미터 | `Sort.by(Sort.Order.asc("name"), ...)` |
| 페이징 | `Pageable`(`PageRequest`) 파라미터 | **페이지 번호는 0부터** |
| 페이지 정보 | 반환 타입 `Page<T>` | `getTotalElements()`, `getTotalPages()` 등 (count 쿼리 추가) |
| JPQL 직접 | `@Query` + `@Param` | 이름이 길어질 때 |
| 조합 | `@Query` + `Sort`/`Pageable` | 정렬·페이징 결합 |
