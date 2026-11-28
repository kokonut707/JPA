# Spring Data JPA 01. 시작하기

## 1. Spring Data JPA란?

- **Spring Boot + Spring Data JPA** 조합으로, 복잡한 설정 없이 DB 연동 기능을 만들 수 있다.
- 핵심: **리포지터리 인터페이스만 정의**하면 Spring Data JPA가 **런타임에 구현체를 만들어 빈으로 등록**하고, DB 연동과 **트랜잭션 처리**를 자동으로 관리한다.
- Chapter 1~20에서 직접 하던 일을 스프링이 대신 해 준다.

| 항목 | 순수 JPA (Chapter 1~3) | Spring Data JPA |
|---|---|---|
| 설정 | `persistence.xml` 작성 | `application.properties` + 자동 설정 |
| EMF/EM | `Persistence.createEntityManagerFactory()`, `createEntityManager()`, `close()` 직접 관리 | **직접 다루지 않음** |
| 트랜잭션 | `begin()` / `commit()` / `rollback()` 직접 호출 | `@Transactional` |
| 데이터 접근 | `em.find()`, `em.persist()` 등 호출 | **리포지터리 인터페이스** 메서드 호출 |
| 구현 코드 | 직접 작성 | **인터페이스만 정의** (구현은 스프링이 생성) |

## 2. 5단계로 사용하기

| 단계 | 내용 |
|---|---|
| 1 | **의존성 추가**: `spring-boot-starter-data-jpa` + DB 드라이버 |
| 2 | **Spring Boot 설정**: `application.properties`에 데이터소스, DB 유형 설정 |
| 3 | **리포지터리 인터페이스 생성**: 엔티티별로 `Repository`를 상속 |
| 4 | **메서드 규칙 정의**: 정해진 규칙에 따라 데이터 접근 메서드 선언 |
| 5 | **리포지터리 주입 및 사용**: 서비스에서 주입받아 사용 |

## 3. 단계별 코드

### 3-1. 의존성 추가 (`pom.xml`)
```xml
<parent>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-parent</artifactId>
    <version>2.7.0</version>
</parent>

<properties>
    <java.version>17</java.version>
</properties>

<dependencies>
    <dependency>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-data-jpa</artifactId>
    </dependency>
    <dependency>
        <groupId>mysql</groupId>
        <artifactId>mysql-connector-java</artifactId>
        <scope>runtime</scope>
    </dependency>
    <dependency>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-test</artifactId>
        <scope>test</scope>
    </dependency>
</dependencies>
```
- `spring-boot-starter-data-jpa` 하나로 Spring Data JPA, Hibernate, JPA API, HikariCP 등이 함께 들어온다. (Chapter 1에서 `hibernate-core`, `hibernate-hikaricp`를 따로 넣던 것과 대비)
- DB 드라이버(MySQL)는 `runtime` 스코프

> **주의: `javax.persistence` vs `jakarta.persistence`**
> 이 예제는 **Spring Boot 2.7.0** (Hibernate 5.x)이라서 엔티티가 `javax.persistence.*`를 import한다. Chapter 1~20(Hibernate 6)은 `jakarta.persistence`였다. **Spring Boot 3.x부터는 `jakarta.persistence`** 를 쓴다.

### 3-2. 설정 (`application.properties`)
```properties
spring.datasource.driver-class-name=com.mysql.cj.jdbc.Driver
spring.datasource.url=jdbc:mysql://localhost/jpabegin?characterEncoding=utf8
spring.datasource.username=jpauser
spring.datasource.password=jpapass
spring.datasource.hikari.maximum-pool-size=5

spring.jpa.database=mysql
spring.jpa.open-in-view=false

logging.level.org.hibernate.SQL=DEBUG
```

| 설정 | 의미 |
|---|---|
| `spring.datasource.*` | DB 연결 정보 (Chapter 1의 `jakarta.persistence.jdbc.*`에 해당) |
| `spring.datasource.hikari.maximum-pool-size` | HikariCP 커넥션 풀 최대 크기 (5) |
| `spring.jpa.database=mysql` | 연동할 DB 유형 (방언 결정) |
| `spring.jpa.open-in-view=false` | OSIV(Open EntityManager In View) 끄기 |
| `logging.level.org.hibernate.SQL=DEBUG` | 실행 SQL 로그 출력 (Chapter 2의 logback 설정과 같은 목적) |

- `open-in-view`: 기본값 `true`이면 웹 요청 전체 동안 영속 컨텍스트가 열려 있다. `false`로 끄면 영속 컨텍스트가 **트랜잭션 범위**로 한정된다. (노트 보충: 끄면 트랜잭션 밖에서 지연 로딩 접근 시 `LazyInitializationException`에 주의)
- `persistence.xml`이 **필요 없다.** `@SpringBootApplication` 패키지(`jpabasic`) 하위의 `@Entity`는 자동으로 스캔된다.

### 3-3. 엔티티 (`User`) – 이전과 동일
```java
import javax.persistence.*;     // Boot 2.7 → javax

@Entity
@Table(name = "user")
public class User {
    @Id
    private String email;
    private String name;

    @Column(name = "create_date")
    private LocalDateTime createDate;

    protected User() {}
    public User(String email, String name, LocalDateTime createDate) { ... }
    public void changeName(String newName) { this.name = newName; }
    ...
}
```

### 3-4. 리포지터리 인터페이스 + 메서드 규칙 (3, 4단계)
```java
public interface UserRepository extends Repository<User, String> {
    Optional<User> findById(String email);
    void save(User user);
    void delete(User user);
}
```
- `Repository<엔티티 타입, 식별자 타입>` 상속 → `Repository<User, String>`
- 필요한 메서드만 **정해진 이름 규칙**(`findById`, `save`, `delete`)으로 선언
- **구현 클래스를 만들지 않는다.** 스프링이 런타임에 프록시 구현체를 만들어 **빈으로 등록**한다.

### 3-5. 리포지터리 주입 및 사용 (5단계)
```java
@Service
public class NewUserService {
    private UserRepository userRepository;

    public NewUserService(UserRepository userRepository) {   // 생성자 주입
        this.userRepository = userRepository;
    }

    @Transactional
    public void saveUser(SaveRequest saveRequest) {
        Optional<User> userOpt = userRepository.findById(saveRequest.getEmail());
        if (userOpt.isPresent()) throw new DupException();
        User newUser = new User(saveRequest.getEmail(), saveRequest.getName(), LocalDateTime.now());
        userRepository.save(newUser);
    }
}
```

## 4. 서비스 코드 비교 (Chapter 3 ↔ Spring Data JPA)

### 이름 변경 – `ChangeNameService`
```java
@Service
public class ChangeNameService {
    private UserRepository userRepository;
    ...

    @Transactional
    public void changeName(String email, String newName) {
        Optional<User> userOpt = userRepository.findById(email);
        User user = userOpt.orElseThrow(() -> new NoUserException());
        user.changeName(newName);          // save 호출 없음!
    }
}
```
- `@Transactional` 메서드가 끝나 커밋될 때 **변경 감지**로 UPDATE가 실행된다. (`userRepository.save()`를 호출하지 않는다.)
- 메서드 시작 시 트랜잭션이 시작되고 EM이 열리며, 메서드가 정상 종료되면 커밋, **런타임 예외**가 발생하면 롤백된다.

### 삭제 – `RemoveUserService`
```java
@Transactional
public void removeUser(String email) {
    Optional<User> userOpt = userRepository.findById(email);
    User user = userOpt.orElseThrow(() -> new NoUserException());
    userRepository.delete(user);
}
```

### 조회 – `GetUserService`
```java
public User getUser(String email) {                    // @Transactional 없음
    Optional<User> userOpt = userRepository.findById(email);
    return userOpt.orElseThrow(() -> new NoUserException());
}
```

### Chapter 3과의 차이

| 항목 | Chapter 3 (순수 JPA) | Spring Data JPA |
|---|---|---|
| EM 생성/종료 | 메서드마다 `EMF.createEntityManager()` / `em.close()` | 없음 (스프링이 관리) |
| 트랜잭션 | `tx.begin()` / `commit()` / `rollback()` + try-catch-finally | **`@Transactional`** 한 줄 |
| 조회 | `em.find()` → `null` 반환 → 직접 null 검사 | `findById()` → **`Optional<User>`** |
| 예외 처리 | 직접 `rollback()` 후 `throw` | 런타임 예외 시 **자동 롤백** |
| 코드 양 | 반복 코드 많음 | 핵심 로직만 남음 |

- 예외 클래스(`NoUserException`, `DupException`)는 `RuntimeException`을 상속한다. (스프링 `@Transactional`은 기본적으로 **런타임 예외**에서 롤백)

## 5. 실행 구조 – `SpringDataJpa01Application`

```java
@SpringBootApplication
public class SpringDataJpa01Application implements CommandLineRunner {
    @Autowired private NewUserService newUserService;
    @Autowired private GetUserService getUserService;
    @Autowired private ChangeNameService changeNameService;
    @Autowired private RemoveUserService removeUserService;

    public static void main(String[] args) {
        SpringApplication.run(SpringDataJpa01Application.class, args);
    }

    @Override
    public void run(String... args) throws Exception { /* 콘솔 명령어 처리 */ }
}
```
- `@SpringBootApplication`: 자동 설정 + 컴포넌트 스캔 (엔티티, `@Service`, 리포지터리 인터페이스 탐색)
- `CommandLineRunner`: 앱 시작 후 `run()` 실행 → Chapter 3처럼 콘솔 명령어를 처리
  - `new 이메일 이름` / `get 이메일` / `change name 이메일 새이름` / `remove 이메일` / `exit`
- `DupException`, `NoUserException`은 `run()`의 `handleXxx()`에서 잡아 메시지만 출력
- `EMF.init()`/`EMF.close()` 같은 코드가 **사라졌다.**

### DDL
```sql
create table jpabegin.user (
  email varchar(50) not null primary key,
  name varchar(50),
  create_date datetime
) engine innodb character set utf8mb4;
```

## 6. 정리

- Spring Data JPA = **리포지터리 인터페이스 선언만으로** DB 연동 코드를 자동 생성
- 5단계: 의존성 → 설정 → 리포지터리 인터페이스 → 메서드 규칙 → 주입해서 사용
- EMF/EM/트랜잭션 관리 코드가 사라지고 `@Transactional`로 대체된다.
- 변경은 여전히 **영속 상태 + 변경 감지**: 조회한 엔티티를 바꾸면 커밋 시 UPDATE (`save()` 불필요)
- Boot 2.7은 `javax.persistence`, Boot 3.x는 `jakarta.persistence`
