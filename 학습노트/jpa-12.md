# Chapter 12. 영속 컨텍스트와 엔티티 라이프사이클

> Chapter 2(코드 구조와 영속 컨텍스트)에서 다룬 개념을 **엔티티 상태 변화와 DB 반영** 관점에서 정리하고, 로그로 확인하는 챕터

## 1. 영속 컨텍스트란?

- **엔티티를 영구히 저장하는 환경**으로, 일종의 **메모리 저장소**
- **EntityManager**가 엔티티 객체를 이 안에서 관리한다.
- 내부적으로 **식별자(ID)를 키로 하는 Map** 형태로 엔티티를 보관한다.
- EntityManager가 만들어질 때 함께 생기고, `em.close()`하면 사라진다. (EM마다 별개의 영속 컨텍스트)

```
EntityManager
 └─ 영속 컨텍스트
     └─ Map<식별자, 엔티티>   예) "a@a.com" → User 객체
```

## 2. 영속 컨텍스트의 특징

### 2-1. 1차 캐시 효과
- **같은 식별자**의 엔티티를 다시 조회하면 DB를 거치지 않고 영속 컨텍스트에 보관된 **객체를 즉시 반환**한다.
- 불필요한 SELECT를 줄여 성능을 최적화한다. (영속 컨텍스트 범위 안에서만 유효)

### 2-2. 동일성 보장
- 같은 식별자로 조회한 객체는 영속 컨텍스트 안에서 **항상 같은 인스턴스**다. (`==` 비교가 `true`)

### 코드로 확인 – `MainRepeatable`
```java
tx.begin();
logger.info("first find");
User first = em.find(User.class, email);     // DB 조회 (SELECT 실행)
logger.info("second find");
User second = em.find(User.class, email);    // 1차 캐시에서 반환 (SELECT 없음)
logger.info("same object: {}", (first == second));   // true
tx.commit();
```

예상되는 로그 순서

| 순서 | 로그 | 의미 |
|---|---|---|
| 1 | `first find` | |
| 2 | `select ... from user where email=?` | 첫 조회: DB 접근 |
| 3 | `second find` | |
| 4 | (SELECT 없음) | 두 번째 조회: 1차 캐시 |
| 5 | `same object: true` | 동일 인스턴스 |

## 3. 엔티티 라이프사이클 (생명주기)

```
        persist()                 detach() / clear() / close()
비영속 ─────────→ 영속 ──────────────────────────────→ 준영속
(New)             (Managed)  ←──────── merge() ───────  (Detached)
                    │  ↑
        remove()    ↓  │ persist()
                  삭제 (Removed)
```

| 상태 | 설명 | 변경 추적 |
|---|---|---|
| **비영속 (New)** | 객체를 `new`로 **생성만 한** 상태. JPA와 무관 | X |
| **영속 (Managed)** | `persist()` 등으로 영속 컨텍스트에 저장되어 **관리를 받는** 상태 | **O** |
| **삭제 (Removed)** | `remove()`로 삭제 처리된 상태 (커밋 시 DELETE) | - |
| **준영속 (Detached)** | `close()`, `detach()`로 영속 컨텍스트에서 **분리된** 상태 | **X** |

### 영속 상태가 되는 경우
```java
em.persist(new User(...));                 // 비영속 → 영속
User u = em.find(User.class, email);       // 조회한 엔티티는 영속 상태
```

### 준영속 상태가 되는 경우
```java
em.detach(u);   // 특정 엔티티만 분리
em.clear();     // 영속 컨텍스트의 모든 엔티티 분리
em.close();     // EM 종료 → 관리하던 모든 엔티티가 준영속
```

## 4. 변경 추적 (Dirty Checking)

- **영속 상태**인 객체는 변경 사항이 생기면, **트랜잭션 커밋 시점**에 자동으로 DB에 반영(UPDATE)된다.
- 원리: 영속 컨텍스트가 엔티티를 보관할 때 **최초 상태(스냅샷)** 를 저장해 두고, flush 시 현재 상태와 비교해 달라진 엔티티의 UPDATE를 실행한다.
- 따라서 `update()` 같은 메서드를 호출하지 않아도 된다.

### 4-1. 영속 상태의 변경 – `updateUser`
```java
tx.begin();
User u = em.find(User.class, email);   // 영속
u.changeName("변경");                    // 값만 변경
logger.info("committing");
tx.commit();                            // UPDATE 실행
logger.info("committed");
```

예상 로그 순서
1. `select ... from user where email=?` (find)
2. `committing`
3. **`update user set create_date=?, name=? where email=?`** ← 커밋 과정에서 실행
4. `committed`
5. `closing` → `closed` (finally의 `em.close()`)

→ **UPDATE는 `changeName()` 호출 시점이 아니라 커밋(flush) 시점**에 실행된다.

### 4-2. 준영속 상태의 변경 (1) – `detachedUser1` (detach 후 변경)
```java
tx.begin();
User u = em.find(User.class, email);   // 영속
em.detach(u);                          // 영속 컨텍스트에서 분리 → 준영속
logger.info("em.detach(u) 실행함");
u.changeName("변경");                    // 객체의 값만 바뀜
tx.commit();                           // UPDATE 없음
```
- 트랜잭션 안에 있어도, 엔티티가 **영속 컨텍스트 밖**이므로 변경이 추적되지 않아 **UPDATE가 실행되지 않는다.**

### 4-3. 준영속 상태의 변경 (2) – `detachedUser2` (커밋/close 이후 변경)
```java
User u = null;
tx.begin();
u = em.find(User.class, email);        // 영속
tx.commit();
em.close();                            // 영속 컨텍스트 종료 → u는 준영속

logger.info("detached user 변경전");
u.changeName("변경");                    // 자바 객체의 값만 변경
logger.info("detached user 변경함");     // SQL 없음
```
- EM이 닫힌 뒤 가져다 쓰는 엔티티는 **준영속**이다. 값을 바꿔도 **DB에는 아무 일도 일어나지 않는다.** (에러도 나지 않는다.)
- 다시 반영하려면 새 EM에서 `merge()`하거나, ID로 다시 조회해서 영속 상태로 만든 뒤 변경한다. (Chapter 3 참고)

### 상태별 변경이 DB에 반영되는가?

| 상태 | 값을 변경하면 | DB 반영 |
|---|---|---|
| 비영속 | 일반 자바 객체 값만 변경 | 반영 X (`persist` 해야 저장) |
| **영속** | 변경 감지 | **커밋 시 UPDATE** |
| 삭제 | | 커밋 시 DELETE |
| 준영속 | 일반 자바 객체 값만 변경 | **반영 X** |

## 5. 대량 작업 시 주의사항

### 문제
- 영속 상태 객체는 변경이 자동 추적되지만, 영속 컨텍스트는 **조회한 모든 엔티티를 메모리에 보관**하고 스냅샷까지 유지한다.
- 수만~수십만 건을 하나씩 조회해서 값을 바꾸면
  - **메모리**를 많이 쓰고
  - flush 시 **변경 감지 비용**(스냅샷 비교)이 커지고
  - 건별로 UPDATE 쿼리가 나가 **쿼리 수도 많아진다.**

### 대안: 직접 쿼리 실행
대량 변경은 엔티티를 영속 컨텍스트에 담지 않고, **쿼리를 직접 실행**하는 쪽이 더 효율적일 수 있다.

```java
stmt.executeUpdate("delete from user where email != ''");   // clearAll()
```

JPA 안에서 쓴다면
```java
tx.begin();
int count = em.createQuery("update User u set u.name = :name where u.createDate < :date")
        .setParameter("name", "휴면")
        .setParameter("date", someDate)
        .executeUpdate();                     // 조건에 맞는 행을 한 번의 UPDATE로 처리
tx.commit();
```
- 한 번의 쿼리로 처리 → 메모리 부담과 쿼리 수가 줄어든다.

### 주의: 직접 쿼리와 영속 컨텍스트의 불일치
- 직접 실행한 UPDATE/DELETE는 **영속 컨텍스트를 거치지 않으므로**, 이미 컨텍스트에 로딩된 엔티티는 **옛 값**을 그대로 들고 있다.
- 필요하면 쿼리 실행 후 `em.clear()`로 컨텍스트를 비우거나, 대량 쿼리를 **먼저** 실행하고 그 뒤에 엔티티를 조회한다.

## 6. 정리

| 항목 | 내용 |
|---|---|
| 영속 컨텍스트 | EM이 엔티티를 관리하는 메모리 저장소 (식별자 → 엔티티 Map) |
| 1차 캐시 | 같은 ID 재조회 시 DB 없이 반환 |
| 동일성 | 같은 EM 안에서 같은 ID는 같은 인스턴스 (`first == second` → true) |
| 라이프사이클 | 비영속 → 영속 → (삭제 / 준영속) |
| 변경 추적 | **영속 상태만**, 커밋 시점에 UPDATE |
| 준영속 | `detach()`/`clear()`/`close()` 후에는 변경해도 DB 미반영 |
| 대량 작업 | 엔티티로 하나씩 처리하지 말고 **직접 쿼리**(단, 영속 컨텍스트와 불일치 주의) |
