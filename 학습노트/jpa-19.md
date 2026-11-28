# Chapter 19. Criteria API

## 1. Criteria란?

- JPQL이 **문자열**로 쿼리를 작성하는 것과 달리, **자바 코드**로 JPA 쿼리를 구성하는 API
- `EntityManager`에서 `CriteriaBuilder`를 얻고, 이를 통해 쿼리와 조건을 **객체로 조립**한다.
- 문자열이 아니라 코드이므로 **컴파일 시점에 검증**할 수 있는 부분이 늘고, **조건을 동적으로 조합**하기 쉽다.

## 2. 기본 사용 흐름

| 단계 | 코드 | 설명 |
|---|---|---|
| 1 | `CriteriaBuilder cb = em.getCriteriaBuilder()` | 쿼리 구성을 위한 **빌더** |
| 2 | `CriteriaQuery<Review> cq = cb.createQuery(Review.class)` | **결과 타입**을 지정해 쿼리 생성 |
| 3 | `Root<Review> root = cq.from(Review.class)` | `from` 절: 조회할 **엔티티** 지정 |
| 4 | `cq.select(root)` / `cq.where(...)` / `cq.orderBy(...)` | 각 절을 메서드로 구성 |
| 5 | `em.createQuery(cq)` | `TypedQuery` 생성 → `getResultList()` |

## 3. 예제 – `MainCriteria`

Chapter 18과 같은 `review` 테이블/`Review` 엔티티를 사용한다.

```java
String hotelId = "H-001";
int mark = 3;

CriteriaBuilder cb = em.getCriteriaBuilder();
CriteriaQuery<Review> cq = cb.createQuery(Review.class);
Root<Review> root = cq.from(Review.class);
cq.select(root);

Predicate p = cb.conjunction();                              // 항상 참인 조건에서 시작
if (hotelId != null) {
    p = cb.and(p, cb.equal(root.get("hotelId"), hotelId));
}
p = cb.and(p, cb.greaterThan(root.get("created"), LocalDateTime.now().minusDays(10)));
if (mark >= 0) {
    p = cb.and(p, cb.ge(root.get("mark"), mark));
}
cq.where(p);

cq.orderBy(
        cb.asc(root.get("hotelId")),
        cb.desc(root.get("id"))
);

TypedQuery<Review> query = em.createQuery(cq);
query.setFirstResult(4);   // 0부터 시작
query.setMaxResults(4);
List<Review> reviews = query.getResultList();
```

### 코드 해설

| 코드 | 의미 | JPQL 대응 |
|---|---|---|
| `cq.from(Review.class)` → `root` | 조회 대상 엔티티 (별칭 역할) | `from Review r` |
| `cq.select(root)` | 엔티티 전체 조회 | `select r` |
| `root.get("hotelId")` | 필드 접근 | `r.hotelId` |
| `cb.equal(a, b)` | 같다 | `=` |
| `cb.greaterThan(a, b)` | 크다 (Comparable) | `>` |
| `cb.ge(a, b)` | 크거나 같다 (Number) | `>=` |
| `cb.and(p1, p2)` | AND 결합 | `and` |
| `cb.conjunction()` | 항상 참인 Predicate (AND 조합의 시작점) | - |
| `cq.orderBy(cb.asc(...), cb.desc(...))` | 정렬 (여러 기준) | `order by` |

위 코드는 아래 JPQL과 같은 의미다.
```
select r from Review r
where r.hotelId = :hotelId
  and r.created > :since
  and r.mark >= :mark
order by r.hotelId asc, r.id desc
```

### 예제 결과 확인
- `initData()`에서 `H-001` 리뷰 8건(id 1~8, 평점 5, 방금 생성)을 저장
- 세 조건(호텔, 최근 10일, 평점 3 이상)을 모두 만족 → 8건 대상
- `hotelId asc, id desc` 정렬 후 4건 건너뛰고 4건 → **id 4, 3, 2, 1**

## 4. 핵심 장점

### 4-1. 동적 쿼리
조건이 **값에 따라 있을 수도 없을 수도** 있을 때 유리하다.

```java
Predicate p = cb.conjunction();
if (hotelId != null) {                 // 값이 있을 때만 조건 추가
    p = cb.and(p, cb.equal(root.get("hotelId"), hotelId));
}
if (mark >= 0) {
    p = cb.and(p, cb.ge(root.get("mark"), mark));
}
cq.where(p);
```
- `and`/`or`를 **조건에 따라 유연하게 조합**할 수 있다.
- 같은 일을 JPQL 문자열로 하면 `"where 1=1"`, `" and ..."` 같은 **문자열 이어 붙이기**가 필요하고 파라미터 바인딩도 따로 관리해야 한다.
  ```java
  // JPQL 문자열 조합 (비교용 예시)
  StringBuilder jpql = new StringBuilder("select r from Review r where 1=1");
  if (hotelId != null) jpql.append(" and r.hotelId = :hotelId");
  if (mark >= 0)       jpql.append(" and r.mark >= :mark");
  ```

### 4-2. 타입 안전성
- `CriteriaQuery<Review>`, `Root<Review>`, `TypedQuery<Review>`처럼 **제네릭으로 타입이 보장**되어 결과 타입 불일치를 컴파일 시점에 잡을 수 있다.
- 쿼리 조각이 문자열 덩어리가 아니라 **메서드 호출**이므로 문법 오류(키워드 오타 등)가 컴파일 단계에서 드러난다.
- 참고(노트 보충): 예제의 `root.get("hotelId")`는 **필드명이 문자열**이라 필드명 오타는 **실행 시점**에 오류가 난다. 필드명까지 컴파일 시점에 검증하려면 **메타모델**(`Review_.hotelId`, Hibernate JPA Metamodel Generator)을 사용한다. 예제는 메타모델 없이 문자열을 쓴다.

## 5. 단점과 주의사항

- **가독성이 떨어진다.** 간단한 쿼리도 코드가 길고, 완성된 쿼리가 어떤 모양인지 한눈에 보기 어렵다.
- **복잡한 서브쿼리, 통계(집계) 쿼리, 통계 데이터 조회**에는 Criteria보다 **JPQL이나 직접 SQL**을 권장한다.
- **목록/상세 조회 화면**을 JPA로 억지로 구현하지 말고, **CQRS 패턴**(Chapter 11) 등으로 조회에 최적화된 기술을 사용하는 것이 좋다.
- 그래서 Criteria는 **"동적 조건이 필요한 비교적 단순한 조회"** 에 한정해서 쓰는 것이 실용적이다.

## 6. JPQL vs Criteria

| 구분 | JPQL | Criteria |
|---|---|---|
| 작성 방식 | 문자열 | 자바 코드 (객체 조립) |
| 가독성 | 좋음 (SQL과 유사) | 낮음 (장황) |
| 컴파일 검증 | 약함 (실행 시 오류) | 상대적으로 강함 (제네릭, 메타모델 사용 시 더 강함) |
| 동적 쿼리 | 문자열 조합 필요 | **조건 조합이 자연스러움** |
| 적합한 경우 | 정적 쿼리, 일반 조회 | **동적 조건 조회** |
| 복잡한 쿼리 | 가능하지만 한계 있음 | 부적합 → JPQL/SQL |

## 7. 정리

- Criteria = **자바 코드로 만드는 JPA 쿼리** (`CriteriaBuilder` → `CriteriaQuery` → `Root` → 절 구성)
- 장점: **동적 쿼리 조합**, **타입 안전성**
- 단점: 장황하고 복잡한 쿼리에는 부적합
- 복잡한 서브쿼리·통계·목록/상세 화면은 **JPQL, SQL, CQRS**를 고려한다.
