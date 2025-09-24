# JDK 21로 통일된 Dockerfile
FROM gradle:8.5-jdk21 AS builder

WORKDIR /app

# Gradle 설정 파일들 먼저 복사 (의존성 캐싱 최적화)
COPY build.gradle settings.gradle gradlew ./
COPY gradle gradle

# 의존성 다운로드
RUN chmod +x gradlew
RUN ./gradlew dependencies --no-daemon

# 소스 코드 복사 및 빌드
COPY src src
RUN ./gradlew bootJar -x test --no-daemon

# ===== 런타임 스테이지 =====
FROM eclipse-temurin:21-jre

# 메타데이터 추가
LABEL maintainer="eclipse-team"
LABEL version="1.0"

# 보안을 위한 비root 사용자 생성
RUN groupadd -r eclipse && useradd -r -g eclipse eclipse

# 필수 패키지 설치 (헬스체크용 curl)
RUN apt-get update && \
    apt-get install -y curl && \
    rm -rf /var/lib/apt/lists/*

# 작업 디렉토리 설정
WORKDIR /app

# 빌드된 JAR 파일 복사
COPY --from=builder /app/build/libs/*.jar app.jar

# 파일 소유권 변경
RUN chown eclipse:eclipse app.jar

# 비root 사용자로 전환
USER eclipse

# 포트 노출
EXPOSE 8080

# 헬스체크 설정
HEALTHCHECK --interval=30s --timeout=3s --start-period=60s --retries=3 \
  CMD curl -f http://localhost:8080/actuator/health || exit 1

# 애플리케이션 실행
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -Djava.security.egd=file:/dev/./urandom -jar app.jar"]