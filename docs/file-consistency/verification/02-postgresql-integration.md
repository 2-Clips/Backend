> 초기 개선·검증 단계의 기록입니다. 현재 제품 구현·최종 측정은 [종합 README](../README.md)를 참고하세요.

# PostgreSQL 통합 검증

## 격리 환경

- JDK: OpenJDK 21.0.12.1, aarch64, macOS 27.2.1, 호스트 메모리 18GiB, 논리 CPU 11개.
- Docker Desktop: Engine 28.3.2, VM 메모리 약 7.65GiB, CPU 11개. Colima는 설치되어 있으나 실행 중이지 않았다. Docker Desktop을 로컬에서 시작했다.
- Testcontainers 1.21.2, `postgres:15-alpine` → 실제 서버 PostgreSQL 15.20. 프로젝트 compose의 postgres:15와 메이저 버전을 맞췄다. 운영 DB 버전은 조회하지 않았다.
- 실행 이미지 digest: `postgres@sha256:9b8a3e9df409af98166c2faa940273f65a7a09fe4d5639c12027106aaaf3f8c1`.
- Hibernate 6.6.18.Final. HikariCP/JDBC의 실제 해석 버전은 metrics의 environment.csv와 의존성 로그를 참조한다.
- 컨테이너는 Gradle 테스트 JVM의 실행마다 새로 생성한다. 각 시나리오는 고유 스키마, 새 EntityManagerFactory, 새 Hikari 풀과 테스트 데이터로 분리한다. 기존 DB와 운영 AWS는 사용하지 않는다.

`PgHarness`는 실제 PostServiceImpl, Spring 트랜잭션 프록시, JpaTransactionManager, 실제 Post/Member/Comment Spring Data JPA Repository와 JdbcTemplate을 사용한다. Repository의 findById 이후 동기화 hook을 두는 decorator는 실제 조회 결과를 그대로 반환하며 SQL을 Mock으로 대체하지 않는다. 검색 저장소만 무동작 대역으로 격리했다. ControlledStorage는 지연·실패·파일 객체 목록을 제어한다.

테스트 메서드에는 자동 롤백을 적용하지 않았다. 서비스 프록시 또는 명시적인 TransactionTemplate이 실제 DB commit/rollback을 실행한다. 기본 application.yml과 SpringBootTest 자동 구성은 사용하지 않는다.

## 성공·실패 수

초기 PostgreSQL 통합 검증 16개가 통과했다. 이후 물리 연결 생명주기와 실험용 진입 제한의 보상 검증을 추가한 전체 **18개가 통과, 실패 0, 오류 0, 건너뜀 0**이었다. 초기/최종 로그와 XML을 별도 보존한다. 최신 전체 검증 및 별도 재실행이 있다면 README와 실행 파일명을 함께 확인한다.

| 검증 | 실제 관측/판정 |
|---|---|
| 독립 저널 + 본 TX 롤백 | 본 TX의 제목 변경 롤백, 별도 커밋한 저널 유지. 삭제 실패로 즉시 정리를 막고 저널 1/객체 2를 관측한 뒤 재시도해 현재 참조만 남음 |
| JPA/JDBC 참여 | 동일 TX의 pg_backend_pid 일치. JPA 제목/JDBC caption 변경이 함께 롤백 |
| 정상 커밋 | 신규 참조 저장·신규 저널 제거·이전 작업 삽입이 반영되고 현재 참조와 객체 일치, 작업 0 |
| flush 실패 | title 101자에 PostgreSQL 22001 발생. 물리 COMMIT_FAIL 0, 기존 참조 보존, 신규 객체 정리 |
| 실제 commit 실패 | 테스트 전용 DEFERRABLE INITIALLY DEFERRED FK 위반. 명시 flush 성공 후 commit에서 23503 및 COMMIT_FAIL 관측. 기존 참조 보존 후 신규 저널 정리 |
| SKIP LOCKED | A가 잠근 작업을 B가 별도 PID로 건너뜀. A 해제 이전에 다른 작업이 삭제됨. 해제 뒤 남은 작업 처리 |
| 동시 수정 2/5/10 | 모든 요청의 같은 version=0 확인. 각 조건 성공 1, 낙관적 충돌 N-1. 실패 요청 신규 파일 정리, 최종 참조=객체, 고아/누락 0 |
| 복수 실제 워커 | 두 FileCleanupWorker가 같은 6개 작업을 조회. DELETE 호출 6회, 누락 없이 작업 0/객체 0 |
| 실행 중 업로드 | 1초 PUT 대기 중 worker 실행. 잠긴 저널을 건너뛰고 현재/신규 파일을 삭제하지 않음 |
| 완료 콜백 연결 | 본 TX의 AFTER_COMPLETION과 본 연결 RETURN 사이에 다른 PID의 BORROW. PUT/DELETE와 연결 연결점 확인 |
| 실험용 진입 제한 | 업로드 실패 보상, 정상 교체, 기존 파일 삭제 실패·재시도를 유지 |

HTTP 409 변환은 기존 ConflictResponseTest의 standalone MockMvc에서 별도로 검증한다. 실제 HTTP 부하를 실행한 것은 아니다.

## 마이그레이션 실험

실제 프로젝트 엔티티 전체를 Hibernate로 임시 PostgreSQL 스키마에 생성한 뒤, 개선 이전 상태를 다음 두 가지로 구성했다.

1. file_cleanup_task 테이블 및 Post.version 컬럼이 없는 상태.
2. file_cleanup_task 테이블이 없고 version 컬럼에는 NULL이 존재하는 상태.

두 상태 모두 기존 Member/Post 데이터를 먼저 저장한 뒤 기존 `docs/file-consistency/sql/001-post-file-consistency.sql` 파일 자체를 실행했다. 기존 제목·파일 URL 보존, NULL→0 보정, version의 DEFAULT 0/NOT NULL을 확인했다. version을 생략한 실제 INSERT의 반환값도 0이었다. 작업 테이블의 PK 중복과 필수 object_key 누락이 실제로 거부됨을 확인하고 인덱스 존재와 Hibernate validate 성공을 검사했다.

이것은 현재 프로젝트 엔티티로 재구성한 스키마의 검증이다. 실제 배포 DB의 과거 수동 변경·모든 이력 DDL·운영 데이터 분포를 복제한 것은 아니다. 작업의 state에는 DB CHECK 제약이 없고 post_id FK도 없다. 상태값은 현재 애플리케이션이 제어하며, 게시글 삭제 후에도 작업을 남기기 위해 FK를 두지 않은 구조를 그대로 검증했다. 모든 가능한 잘못된 기존 스키마에 대한 멱등 복구를 보장하지 않는다.

## 독립 PostgreSQL + 실제 JVM 종료

PgCrashProbe는 부모의 PostgreSQL 컨테이너를 유지하고 별도 애플리케이션 JVM을 실행한다. 같은 제품 PostFileCleanup과 실제 JPA Repository를 사용하며 파일 저장소는 임시 디렉터리다.

| 종료 위치 | 실제 종료 코드 | 새 JVM 복구 후 |
|---|---:|---|
| PUT 완료 직후, DB 참조 저장 전 | 23 | 사전 커밋한 저널로 객체 정리. Post 0, 작업 0, 실제 파일 0 |
| 게시글 삭제 commit 직후, 완료 콜백 전 | 24 | 커밋된 이전 파일 정리 작업 실행. Post 0, 작업 0, 실제 파일 0 |
| DELETE 성공 및 작업 DELETE SQL 후, 작업 제거 commit 전 | 25 | 미커밋 작업 제거 롤백으로 작업 재등장. 없는 객체 DELETE를 안전하게 반복해 작업 0 |

부모가 실제 프로세스 exit code와 남은 PostgreSQL 작업 행을 확인하고, 신규 JVM은 스키마를 validate하며 recovery를 수행한다. 워커 객체 재생성을 JVM 재시작이라고 표현하지 않는다. 이 검증도 전체 Boot 애플리케이션의 운영 설정 기동이나 서버 전원 차단, 실제 외부 저장소의 늦은 PUT을 검증한 것은 아니다.

## H2와의 차이

기존 33개 H2/Mockito/MVC 테스트는 보존했다. PostgreSQL에서는 실제 JSONB, pg_backend_pid, FOR UPDATE SKIP LOCKED, MVCC, deferred FK commit 실패, 네이티브 마이그레이션과 validate를 추가로 검증했다. H2 PostgreSQL 모드를 실제 엔진과 동일하다고 가정하지 않았으며 이번에 새로운 정합성 결함이 확인된 것으로 과장하지 않는다. 이번에 명확히 재현한 추가 결함은 Hikari 풀 자원 고갈이다.

## 재현 명령

Backend에서 Docker가 실행 중인 상태로 다음 명령을 실행한다. 컨테이너 다운로드가 필요할 수 있다.

```sh
./gradlew postgresVerification --rerun-tasks
./gradlew postgresVerification --tests '*PostgresIntegrationTest.deferredConstraintFailsAtRealCommitAfterSuccessfulFlush' --rerun-tasks
./gradlew postgresVerification --tests '*PostgresIntegrationTest.processCrashRecoveryAgainstIndependentPostgres' --rerun-tasks
./gradlew test --tests 'com.eclipse.consistency.*' --rerun-tasks
```

기본 전체 애플리케이션 기동이나 프로젝트 docker-compose 실행은 하지 않는다. 테스트 전용 계정은 컨테이너에서만 생성하는 합성 계정이다. 운영 인증정보를 복사하거나 출력하지 않았다.
