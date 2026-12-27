# ---- 1단계: 빌드 ----
FROM eclipse-temurin:21-jdk AS build
WORKDIR /workspace

# 의존성 캐시를 살리기 위해 빌드 설정 파일을 먼저 복사한다
COPY gradlew settings.gradle build.gradle ./
COPY gradle gradle
# Windows 줄바꿈(CRLF)과 실행 권한 문제 방지
RUN sed -i 's/\r$//' gradlew && chmod +x gradlew
RUN ./gradlew --no-daemon dependencies > /dev/null 2>&1 || true

COPY src src
# 테스트는 CI에서 돌리므로 이미지 빌드에서는 건너뛴다
RUN ./gradlew --no-daemon bootJar -x test \
    && cp "$(ls build/libs/*.jar | grep -v plain | head -n 1)" /workspace/app.jar

# ---- 2단계: 실행 ----
FROM eclipse-temurin:21-jre
WORKDIR /app

# root가 아닌 전용 사용자로 실행한다
RUN groupadd --system app && useradd --system --gid app --no-create-home app
COPY --from=build /workspace/app.jar app.jar
USER app

ENV TZ=Asia/Seoul
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
