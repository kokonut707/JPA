# Spring Data JPA 04. Specification

## 1. Specification이란?

- JPA **Criteria**(Chapter 19)로 **검색 조건을 만드는 인터페이스**
- 조건 하나를 `Specification` 객체로 표현하고, 이를 **조합**해서 동적 쿼리를 구성한다.
- `toPredicate()` 메서드에서 Criteria API(`Root`, `CriteriaQuery`, `CriteriaBuilder`)로 `Predicate`를 만든다.

```java
public interface Specification<T> {
    Predicate toPredicate(Root<T> root, CriteriaQuery<?> query, CriteriaBuilder cb);
    // + and(), or(), where() 등 조합 메서드
}
```

## 2. 리포지터리에 적용

```java
public interface UserRepository extends Repository<User, String> {
    void save(User u);
    List<User> findAll(Specification<User> spec);
    Page<User> findAll(Specification<User> spec, Pageable pageable);
}
```
- **`findAll(Specification)`** 에 검색 조건 객체를 전달하면 해당 조건으로 조회한다.
- `findAll(spec, Pageable)`처럼 **페이징/정렬(`Sort`, `Pageable`)** 을 함께 전달할 수 있다.
- 예제는 `JpaSpecificationExecutor`를 상속하지 않고, **필요한 메서드만 시그니처대로 선언**했다.

## 3. Specification 구현

### 3-1. 클래스로 구현 – `UserNameSpecification`
```java
public class UserNameSpecification implements Specification<User> {
    private final String value;

    public UserNameSpecification(String value) {
        this.value = value;
    }

    @Override
    public Predicate toPredicate(Root<User> root, CriteriaQuery<?> query, CriteriaBuilder cb) {
        return cb.like(root.get("name"), "%" + value + "%");
    }
}
```
```java
UserNameSpecification spec = new UserNameSpecification("이름");
List<User> users = userRepository.findAll(spec);          // name like '%이름%'
```
- 조건마다 클래스를 만들어야 해서 **번거롭다.**

### 3-2. 람다식으로 구현 – `UserSpecs`
`Specification`은 추상 메서드가 하나(`toPredicate`)라서 **람다식**으로 만들 수 있다.

```java
public class UserSpecs {
    public static Specification<User> nameLike(String value) {
        return (root, query, cb) -> cb.like(root.get("name"), "%" + value + "%");
    }

    public static Specification<User> createdAfter(LocalDateTime dt) {
        return (root, query, cb) -> cb.greaterThan(root.get("createDate"), dt);
    }
}
```
- 조건별 **정적 팩토리 메서드**를 한 클래스에 모아 두면 재사용하기 좋다.
- `root.get("필드명")`은 Chapter 19처럼 **엔티티 필드명 문자열**

## 4. 조건 조합 – `and`, `or`

```java
Specification<User> nameSpec = UserSpecs.nameLike("이름1");
Specification<User> afterSpec = UserSpecs.createdAfter(LocalDateTime.now().minusHours(1));
Specification<User> compositespec = nameSpec.and(afterSpec);
List<User> users2 = userRepository.findAll(compositespec);
```
```java
// 체이닝
Specification<User> spec3 = UserSpecs.nameLike("이름2")
        .and(UserSpecs.createdAfter(LocalDateTime.now().minusHours(1)));
```
- `spec.and(other)` → `조건1 and 조건2`
- `spec.or(other)` → `조건1 or 조건2`
- 이름 `like '%이름1%'` 이면서 최근 1시간 이내 → 이름1, 이름10~19 (20명 저장 기준 **11건**)
- `이름2` 조건 → 이름2, 이름20 (**2건**)

### 페이징 결합
```java
Page<User> pageUsers = userRepository.findAll(spec3, PageRequest.of(0, 3));
```
- 조건 2건에 크기 3의 첫 페이지 → 2건
- `Sort`나 `Pageable`을 **`findAll`에 함께 전달**하면 정렬·페이징이 적용된다.

## 5. 선택적 조합 – `Specification.where(null)`

검색 화면처럼 **조건이 있을 때만** 추가하고 싶을 때.

```java
Specification<User> spec = Specification.where(null);      // 빈 조건에서 시작
if (hasText(keyword)) spec = spec.and(UserSpecs.nameLike(keyword));
if (dt != null)       spec = spec.and(UserSpecs.createdAfter(dt));
List<User> users = userRepository.findAll(spec);
```
- `Specification.where(null)` : **아무 조건도 없는 Specification**의 시작점 (조건이 하나도 없으면 전체 조회)
- 조건이 있을 때만 `and`로 덧붙인다. → Chapter 19의 `cb.conjunction()` + `if`와 같은 발상
- `and(null)`처럼 `null` Specification은 **무시**되므로 조합이 편하다.

## 6. 보조 클래스 – `SpecBuilder`

`if` 문이 늘어나 코드가 복잡해지면 **조건 조합을 돕는 빌더 클래스**를 만든다.

```java
public class SpecBuilder {
    public static <T> Builder<T> builder(Class<T> type) {
        return new Builder<T>();
    }

    public static class Builder<T> {
        private List<Specification<T>> specs = new ArrayList<>();

        private void addSpec(Specification<T> spec) {
            if (spec != null) specs.add(spec);
        }

        public Builder<T> and(Specification<T> spec) {
            addSpec(spec);
            return this;
        }

        public Builder<T> ifHasText(String str, Function<String, Specification<T>> specSupplier) {
            if (StringUtils.hasText(str)) addSpec(specSupplier.apply(str));
            return this;
        }

        public Builder<T> ifTrue(Boolean cond, Supplier<Specification<T>> specSupplier) {
            if (cond != null && cond.booleanValue()) addSpec(specSupplier.get());
            return this;
        }

        public <V> Builder<T> ifNotNull(V value, Function<V, Specification<T>> specSupplier) {
            if (value != null) addSpec(specSupplier.apply(value));
            return this;
        }

        public Specification<T> toSpec() {
            Specification<T> spec = Specification.where(null);
            for (Specification<T> s : specs) spec = spec.and(s);
            return spec;
        }
    }
}
```

### 사용
```java
String keyword = "";
LocalDateTime dt = LocalDateTime.now().minusMinutes(1);

Specification<User> specs = SpecBuilder.builder(User.class)
        .ifHasText(keyword, str -> UserSpecs.nameLike(str))     // 빈 문자열이면 건너뜀
        .ifNotNull(dt, value -> UserSpecs.createdAfter(value))  // null이 아니면 추가
        .toSpec();
List<User> users4 = userRepository.findAll(specs);
```

| 메서드 | 동작 |
|---|---|
| `ifHasText(str, fn)` | 문자열에 **내용이 있을 때만** 조건 추가 |
| `ifNotNull(value, fn)` | 값이 **null이 아닐 때만** 조건 추가 |
| `ifTrue(cond, supplier)` | 조건이 **true일 때만** 조건 추가 |
| `and(spec)` | 무조건 추가 |
| `toSpec()` | `where(null)`에서 시작해 모두 `and`로 결합 |

- 예제에서는 `keyword`가 빈 문자열이라 이름 조건은 빠지고, 최근 1분 이내 조건만 적용된다. (20명 모두 해당)
- 참고: 예제의 `users4` 로그는 `users3.size()`를 출력하고 있어, `users4`의 실제 개수와 다를 수 있다.

## 7. Specification과 JPQL/Criteria

| 구분 | JPQL / `@Query` | Specification |
|---|---|---|
| 작성 | 문자열 | 코드 (Criteria) |
| 동적 조건 | 문자열 조합이 번거로움 | **조건 객체 조합** (`and`/`or`) |
| 재사용 | 쿼리 단위 | **조건 단위** 재사용 |
| 적합 | 고정 쿼리 | **검색 조건이 자주 바뀌는 조회** |

- Chapter 19의 주의와 같다: **복잡한 서브쿼리/통계 쿼리**에는 부적합 → JPQL, SQL 사용

## 8. 정리

- `Specification` = Criteria 기반 **검색 조건 객체** (`toPredicate`)
- 리포지터리에 `findAll(Specification)` / `findAll(Specification, Pageable)` 선언
- **람다식**으로 조건을 만들고 `UserSpecs` 같은 클래스에 모아 둔다.
- `and`/`or`로 조합, `Specification.where(null)`에서 시작해 **조건이 있을 때만** 추가
- 코드가 복잡해지면 `SpecBuilder` 같은 **보조 클래스**로 정리한다.
