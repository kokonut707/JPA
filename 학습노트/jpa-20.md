# Chapter 20. 실무에서 유용한 매핑 기능 (JPA 기초 시리즈 마무리)

| 기능 | 종류 | 용도 |
|---|---|---|
| `AttributeConverter` | **JPA 표준** | 자바 타입 ↔ DB 컬럼 타입 변환 |
| `@Formula` | Hibernate | SQL 결과를 엔티티 속성에 매핑 (조회 전용) |
| `@DynamicUpdate` / `@DynamicInsert` | Hibernate | 변경/값이 있는 컬럼만 UPDATE/INSERT |
| `@Immutable` | Hibernate | 변경 추적 제외 (조회 전용 엔티티) |
| `@Subselect` | Hibernate | 쿼리 결과 자체를 엔티티로 매핑 (뷰처럼) |
| `@CreationTimestamp` / `@UpdateTimestamp` | Hibernate | 생성/수정 시각 자동 관리 |

> `org.hibernate.annotations` 패키지의 어노테이션은 JPA 표준이 아니라 **Hibernate 전용**이다. 구현체를 바꾸면 쓸 수 없다.

## 1. 예제 구성

### 테이블 (`ddl.sql`)
```sql
create table jpabegin.notice (
  notice_id integer not null auto_increment primary key,
  title varchar(200) not null,
  content varchar(200) not null,
  open_yn char(1),               -- 'Y' / 'N'
  cat varchar(10)                -- 카테고리 코드
) engine innodb character set utf8mb4;

create table jpabegin.category (
  cat_id varchar(10) not null primary key,
  name varchar(20) not null
) engine innodb character set utf8mb4;

create table jpabegin.article (
  article_id integer not null auto_increment primary key,
  title varchar(200),
  writer_id integer,
  written_at datetime,
  content mediumtext
) engine innodb character set utf8mb4;

create table jpabegin.writer (
  id integer not null auto_increment primary key,
  name varchar(100)
) engine innodb character set utf8mb4;
```
- `notice`, `category`는 **AttributeConverter / @Formula / @DynamicUpdate / @Immutable** 예제용
- `article`, `writer`는 **@Subselect** 예제용 (이 두 테이블은 엔티티로 매핑하지 않는다)

## 2. AttributeConverter – 타입 변환

### 문제
- 자바에서는 `boolean opened`로 쓰고 싶은데, DB 컬럼은 `open_yn char(1)` (`'Y'`/`'N'`)
- 기본 매핑으로는 `boolean` ↔ `char(1)`의 `Y/N` 변환을 알 수 없다.

### 변환기 – `BooleanYesNoConverter`
```java
public class BooleanYesNoConverter implements AttributeConverter<Boolean, String> {
    @Override
    public String convertToDatabaseColumn(Boolean attribute) {
        return Objects.equals(Boolean.TRUE, attribute) ? "Y" : "N";
    }

    @Override
    public Boolean convertToEntityAttribute(String dbData) {
        return "Y".equals(dbData) ? true : false;
    }
}
```
- `AttributeConverter<엔티티 속성 타입, DB 컬럼 타입>` 구현 (`jakarta.persistence`, JPA 표준)

| 메서드 | 방향 |
|---|---|
| `convertToDatabaseColumn` | 엔티티 → DB (저장/수정 시): `true` → `"Y"`, 그 외 → `"N"` |
| `convertToEntityAttribute` | DB → 엔티티 (조회 시): `"Y"` → `true`, 그 외 → `false` |

### 적용 – `@Convert`
```java
@Column(name = "open_yn")
@Convert(converter = BooleanYesNoConverter.class)
private boolean opened;
```
- 필드에 `@Convert(converter = ...)`로 **명시 적용**
- 노트 보충: 변환기 클래스에 `@Converter(autoApply = true)`를 붙이면 해당 타입(`Boolean`) 필드에 **자동 적용**된다. 예제는 `@Convert`로 필드마다 지정하는 방식이다.
- 활용 예: Boolean ↔ `Y/N`, 코드 값 ↔ enum, 암호화/복호화 등

## 3. @Formula – SQL 결과를 속성에 매핑

```java
@Column(name = "cat")
private String categoryCode;

@Formula("(select c.name from category c where c.cat_id = cat)")
private String categoryName;
```
- `@Formula`에 **SQL(서브쿼리 포함)** 을 넣으면, 그 **실행 결과가 엔티티 속성 값**이 된다.
- 엔티티를 조회하는 SELECT에 **컬럼처럼 포함**되어 함께 조회된다. (별도의 쿼리 호출이 아님)
- **조회 전용**이다. INSERT/UPDATE에는 포함되지 않는다.
- 괄호 `( ... )`로 감싼 SQL을 쓴다.
- `cat`은 **DB 컬럼 이름**이다. (필드명 `categoryCode`가 아님)

### 동작 – `MainNotice`
```java
insertNotice("t1", "c1", false, "C1");   // 카테고리 C1 → categoryName: 카테고리1
insertNotice("t2", "c2", true, null);    // 카테고리 없음 → categoryName: null
printNotice(id1);
printNotice(id2);
```
- `initData()`에서 `category`에 `('C1','카테고리1')`, `('C2','카테고리2')`를 JDBC로 넣어 둔다.
- `em.find(Notice.class, id)` 시 `categoryName`이 **서브쿼리 결과로 채워져** `toString()`에 출력된다.
- 카테고리 코드가 `null`이면 서브쿼리 결과도 `null`

## 4. @DynamicUpdate / @DynamicInsert

기본 동작
- **UPDATE**: 변경된 컬럼이 하나여도 **모든 컬럼**을 SET에 포함
- **INSERT**: 값이 `null`이어도 **모든 컬럼**을 포함

### @DynamicUpdate – 변경된 컬럼만 UPDATE
```java
@Entity
@Table(name = "notice")
@DynamicUpdate
public class Notice { ... }
```
```java
Notice notice = em.find(Notice.class, id);
notice.open();          // opened만 변경
tx.commit();
```

| 설정 | 실행되는 UPDATE |
|---|---|
| 기본 | `update notice set title=?, content=?, open_yn=?, cat=? where notice_id=?` |
| **`@DynamicUpdate`** | `update notice set open_yn=? where notice_id=?` (변경된 컬럼만) |

- 컬럼이 많거나 **대용량 컬럼(TEXT 등)** 이 있을 때 불필요한 값 전송을 줄인다.
- `@Formula` 필드는 UPDATE에 포함되지 않는다.
- 대신 **쿼리를 실행 시점마다 동적으로 생성**하므로 약간의 비용이 있다.

### @DynamicInsert – 값이 있는(null이 아닌) 컬럼만 INSERT (노트 보충, 예제 코드 없음)
```java
@Entity
@DynamicInsert
public class Notice { ... }
```
- `null`인 필드는 INSERT 컬럼 목록에서 **제외**된다.
- DB 컬럼의 **기본값(default)** 을 활용하고 싶을 때 유용하다. (null을 명시적으로 넣으면 기본값이 적용되지 않기 때문)

## 5. @Immutable – 변경 추적 제외

```java
@Entity
@Table(name = "notice")
@Immutable
public class NoticeReadonly {
    @Id
    @Column(name = "notice_id")
    private Long id;
    private String title;
    private String content;

    @Column(name = "open_yn")
    @Convert(converter = BooleanYesNoConverter.class)
    private boolean opened;

    @Column(name = "cat")
    private String categoryCode;

    @Formula("(select c.name from category c where c.cat_id = cat)")
    private String categoryName;

    protected NoticeReadonly() {}
    // getter만 제공
}
```
- `@Immutable` 엔티티는 **변경 추적(Dirty Checking) 대상에서 제외**된다. → 값을 바꿔도 UPDATE가 실행되지 않는다.
- 변경 감지를 위한 **스냅샷 비교 비용이 없어져 성능이 최적화**된다. (조회가 많은 대량 데이터에 유리)
- **조회 전용 엔티티**에 사용한다. (setter/변경 메서드도 두지 않는다.)
- 같은 `notice` 테이블을 두 엔티티가 매핑한다.

| 엔티티 | 용도 | 특징 |
|---|---|---|
| `Notice` | **변경용** | 변경 메서드(`open()`), `@DynamicUpdate` |
| `NoticeReadonly` | **조회용** | `@Immutable`, getter만 (+ `categoryName` getter 제공) |

→ Chapter 11에서 본 **CQRS(변경 모델과 조회 모델 분리)** 를 JPA 안에서 단순하게 적용한 형태

## 6. @Subselect – 쿼리 결과를 엔티티로

테이블이 아니라 **SELECT 쿼리 결과 자체를 엔티티로 매핑**한다. DB의 **뷰(View)** 처럼 동작한다.

```java
@Subselect(
    """
    select a.article_id, a.title, w.name as writer, a.written_at
    from article a left join writer w on a.writer_id = w.id
    """)
@Entity
@Immutable
public class ArticleListView {
    @Id
    @Column(name = "article_id")
    private Long id;
    private String title;
    private String writer;

    @Column(name = "written_at")
    private LocalDateTime writtenAt;

    protected ArticleListView() {}
    // getter만 제공
}
```
- `@Table` 대신 **`@Subselect("쿼리")`** 를 사용한다. (Java 17의 **텍스트 블록** `"""` 로 여러 줄 SQL 작성)
- 쿼리 결과의 컬럼(`article_id`, `title`, `writer`, `written_at`)을 필드에 매핑한다.
- `article` + `writer`를 **조인한 결과**(작성자 이름 포함)를 하나의 엔티티로 다룰 수 있다.
- 읽기 전용이므로 **`@Immutable`을 함께** 쓰는 것이 일반적이다.

### 동작 – `MainArticle`
```java
TypedQuery<ArticleListView> query = em.createQuery(
        "select a from ArticleListView a " +
        "where a.writtenAt >= :since " +
        "order by a.id desc",
        ArticleListView.class);
query.setParameter("since", LocalDateTime.now().minusDays(7));
List<ArticleListView> list = query.getResultList();
```
- 일반 엔티티처럼 **JPQL로 조건·정렬·페이징**을 사용할 수 있다.
- Hibernate가 `@Subselect`의 쿼리를 **서브쿼리(파생 테이블)** 로 감싸 실행한다. (예상 형태: `select ... from (select a.article_id, ... from article a left join writer w ...) a where written_at >= ? order by article_id desc`)

### 활용
- **목록 화면용 조회 모델**: 여러 테이블을 조인한 결과를 엔티티 연관 매핑 없이 가져오기
- Chapter 15~17의 조언("조회는 전용 쿼리로, 연관 매핑은 지양")과 연결된다. `Article`과 `Writer`를 연관 매핑하지 않고도 작성자 이름을 포함한 목록을 얻는다.
- 노트 보충: `@Subselect`가 참조하는 테이블(`article`, `writer`)의 변경이 쿼리 실행 전에 flush 되도록 하려면 Hibernate의 `@Synchronize({"article", "writer"})`를 함께 쓴다.

## 7. 기타 하이버네이트 어노테이션 – 생성/수정 시각 (노트 보충, 예제 코드 없음)

```java
@CreationTimestamp
private LocalDateTime created;     // INSERT 시 현재 시각 자동 설정

@UpdateTimestamp
private LocalDateTime modified;    // UPDATE 시 현재 시각 자동 갱신
```
- Chapter 4의 `Hotel`은 생성자에서 `created`, `lastModified`를 직접 채웠다. 이 어노테이션을 쓰면 **생성/수정 시각을 JPA가 자동 관리**한다.

## 8. 정리

| 기능 | 핵심 |
|---|---|
| `AttributeConverter` | `boolean` ↔ `'Y'/'N'`처럼 타입 불일치 해결. 필드에 `@Convert` |
| `@Formula` | 서브쿼리 결과를 속성으로 (조회 전용, 컬럼처럼 함께 조회) |
| `@DynamicUpdate` | 변경된 컬럼만 UPDATE (예: `set open_yn=?`) |
| `@DynamicInsert` | null이 아닌 컬럼만 INSERT |
| `@Immutable` | 변경 추적 제외, 조회 전용 엔티티, 성능 최적화 |
| `@Subselect` | 쿼리 결과를 엔티티로 (뷰처럼), `@Immutable`과 함께 |
| `@CreationTimestamp` / `@UpdateTimestamp` | 생성/수정 시각 자동 관리 |

## 9. JPA 기초 시리즈 돌아보기

| 챕터 | 주제 |
|---|---|
| 1~3 | 시작, 코드 구조, 영속 컨텍스트, 엔티티 CRUD |
| 4~5 | 엔티티 매핑 설정, 식별자 생성 방식 |
| 6~7 | `@Embeddable`, `@SecondaryTable` |
| 8~10 | 값 콜렉션 (Set / List / Map) |
| 11~12 | N+1·CQRS, 영속 컨텍스트와 라이프사이클 |
| 13~17 | 연관 매핑 (1:1, N:1, 1:N), 영속성 전파, 설계 원칙 |
| 18~19 | JPQL, Criteria |
| 20 | 변환기, `@Formula`, `@Dynamic*`, `@Immutable`, `@Subselect` |

- 공통 메시지: **연관 매핑은 최소화하고, 값 타입과 ID 참조를 우선**하며, **조회는 전용 모델/쿼리**로 분리한다.
