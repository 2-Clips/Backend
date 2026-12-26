# E-Clips: 게시글 파일 정합성과 트랜잭션 경계 개선

**팀 프로젝트 종료 후 개인적으로 진행한 백엔드 개선 작업**이다. 팀 결과물의 `dev` 커밋 `a771689`를 기준으로 `fix/post-file-transactions`에서 장애를 재현하고, 보상 처리와 트랜잭션 분리를 구현·검증했다. 팀의 `main`·`dev`에는 병합하지 않았다. 현재 저장소는 private이므로 외부 열람자는 별도의 읽기 권한이 필요하다. 운영 AWS·DB에 접속하거나 마이그레이션을 적용하지 않았다.

게시글 DB 변경과 객체 저장소 변경은 하나의 로컬 트랜잭션으로 묶이지 않는다. 이 작업은 **DB가 참조하는 파일을 지키고, 실패한 업로드와 삭제 작업을 재시작 후에도 추적**하는 데서 출발했다. 이후 보상 처리를 추가한 구조에서도 외부 I/O 동안 DB 연결을 점유하는 문제가 드러나, DB 작업과 외부 I/O의 경계를 다시 나눴다.

## 먼저 볼 내용

- [최종 설계 결정과 상태 전이](transaction-refactoring/02-design-decision.md)
- [동시성·장애 복구 검증](transaction-refactoring/04-consistency-tests.md)
- [성능 비교 전체 표와 측정 한계](transaction-refactoring/05-performance.md)
- [실제 집계 CSV](evidence/comparison.csv) · [집계 JSON](evidence/comparison.json) · [테스트 결과](evidence/test-results.json)
- [PR 제목·본문 초안](PR-DRAFT.md) · [공개 범위와 제외 파일](PUBLICATION.md)

## 문제 발견 배경과 원인

게시글 수정·삭제의 코드 흐름을 점검하며 업로드에는 `s3Id`, 삭제에는 `postId`를 사용하는 식별자 불일치를 발견했다. DB 롤백은 S3 업로드를 취소하지 않으며, 여러 파일 중 일부만 성공한 뒤 실패하면 성공한 객체가 고아로 남을 수 있었다. 메모리 콜백만으로 보상하면 프로세스 종료 시 정리 의도도 사라진다.

원래 코드의 일반 UUID 경로에서는 삭제 식별자 불일치 때문에 기존 이미지 삭제 자체가 실행되지 않았다. 따라서 **기존 이미지 유실이 실제로 재현됐다고 주장하지 않는다.** 재현된 고아 파일·누락된 정리와, 삭제 경로를 바로잡았을 때 보호해야 하는 순서·경합 문제를 구분했다. [초기 재현 기록](02-failure-reproduction.md)에 상세 조건을 남겼다.

1차로 정리 저널과 커밋 이후 삭제를 도입했지만, 외부 업로드를 기다리는 상위 트랜잭션 안에서 저널을 `REQUIRES_NEW`로 저장했다. 요청이 풀의 연결을 모두 차지하면 내부 트랜잭션에 필요한 연결을 얻지 못했다. 삭제 워커도 외부 DELETE를 기다리는 동안 연결을 보유해 일반 조회까지 지연시켰다.

## 개선 전후 구조

### 개선 전: 초기 보상 구조 A

아래 A는 원래 팀 코드가 아니라 **1차 정합성 개선을 적용한 뒤 동결한 비교 기준**이다. 원래 팀 코드에는 내구성 있는 정리 저널이 없었다.

```mermaid
flowchart TD
    Request[게시글 쓰기 요청] --> Outer[상위 DB 트랜잭션과 연결 보유]
    Outer --> Journal[REQUIRES_NEW 정리 저널 저장]
    Journal --> Put[S3 PUT 대기]
    Put --> Commit[게시글 커밋]
    Commit --> Cleanup[정리 트랜잭션 시작]
    Cleanup --> Delete[S3 DELETE 대기 중 연결 보유]
    Delete --> Done[정리 완료]
    Outer -. 풀 소진 시 내부 연결 획득 대기 .-> Journal
```

### 개선 후: 제품 구조 C

```mermaid
flowchart TD
    Request[게시글 쓰기 요청] --> Facade[트랜잭션 없는 Facade]
    Facade --> Prepare[짧은 TX: 권한 확인과 UPLOADING 저널]
    Prepare --> Put[TX 밖: 제한된 시간 동안 PUT]
    Put --> Finalize[짧은 TX: 권한과 버전 재확인]
    Finalize --> Atomic[게시글 변경과 파일 채택 및 기존 파일 퇴역을 함께 커밋]
    Atomic --> Response[응답과 커밋 이후 검색 반영]
    Prepare -. 실패 또는 프로세스 종료 .-> Worker[복구 워커]
    Atomic --> Worker
    Worker --> Claim[짧은 TX: 참조 검사와 token 및 lease claim]
    Claim --> Delete[TX 밖: 정확한 키 DELETE]
    Delete --> Result[짧은 TX: 소유 token 확인 후 완료 또는 재시도]
    Result -. 실패 업로드의 늦은 PUT 재확인 .-> Worker
```

Facade는 상위 트랜잭션과 빈 트랜잭션 동기화에서도 진입을 거부한다. DB 변경은 `TransactionTemplate` 내부로 한정하고, OSIV의 오래된 엔티티를 비운 뒤 권한과 `@Version`을 다시 확인한다. 파일 채택과 게시글 변경은 같은 커밋에서 확정한다. 워커는 `UPLOADING / READY / PROCESSING / BLOCKED` 상태와 소유 token·lease를 사용하며, 전체 게시글 JSONB 참조를 검사한 뒤 삭제한다. S3의 HTTP 200 안에 담긴 객체별 삭제 실패도 실패로 처리한다.

## 해결 방안 비교와 선정 근거

| 대안 | 효과 | 비용·한계 | 판단 |
|---|---|---|---|
| 풀 크기 증설 | 일시적인 연결 여유 확보 | I/O 점유와 중첩 연결 의존이 남고 DB 연결 예산 증가 | 근본 대안으로 선택하지 않음 |
| A + 동시 진입 4개 제한(B) | 연결 고갈 완화, 구현 단순 | 큐 대기와 진입 timeout, 삭제 워커 점유는 별도 문제 | 비교 실험에 보존 |
| DB TX와 외부 I/O 분리(C) | 파일 대기 동안 연결 반환, 지속 가능한 보상 기록 | 상태·lease·재확인·재조회 복잡성 증가 | 제품 구현으로 선정 |
| 메모리 콜백만 사용 | 구현 비용 작음 | 프로세스 종료 후 정리 의도 유실 | 내구성 요구에 부족 |
| 메시지 브로커 기반 비동기화 | 독립적인 처리·확장 가능 | 브로커·전달 중복·운영 비용, 응답 계약 재검토 | 현재 범위에서 미도입 |

DB와 S3의 원자적 커밋을 구현한 것은 아니다. 새 객체를 먼저 준비하고 DB에서 채택한 뒤 퇴역 객체를 정리하는 방식으로 실패를 추적한다. HTTP 입력·응답 계약은 유지하고, 충돌은 HTTP 409로 반환한다.

## 실제 측정 결과와 테스트 환경

최종 비교는 **240개 실험, 서비스·워커 호출 6,606회**, 조건별 3회 반복이다. A=동결한 1차 개선, B=A+진입 제한 4개, C=최종 TX 분리 구현이다. 중간 C 결과를 제외하고 마지막 제품 코드로 재측정한 C 84개 조건을 사용했다. A/B와 최종 C는 별도 실행이므로 장비 부하·JIT 차이를 완전히 통제하지 못한다.

| 조건 | A | B | C |
|---|---:|---:|---:|
| 풀 10·동시 5·PUT 1초: 성공/시도 | 15/15 | 15/15 | 15/15 |
| 같은 조건: 연결 점유 p95 | 1,035.41ms | 1,039.71ms | **19.80ms** |
| 같은 조건: 서비스 호출 p95 | 1,040.07ms | 2,068.05ms | 1,037.77ms |
| 풀 10·동시 10·PUT 3초: 혼합 조회 p95 | 2,721.60ms | 32.17ms | **10.06ms** |
| 풀 10·동시 50·PUT 3초: 성공/시도 | 6/150 | 120/150 | **150/150** |
| 워커 10·DELETE 3초: 혼합 조회 p95 | 2,825.81ms | 미측정 | **46.45ms** |

A의 실패는 연결 획득 timeout, B의 마지막 조건 실패 30건은 진입 대기 timeout이다. 실패가 빨리 끝나는 A와 성공을 기다린 C의 호출 지연을 단순 속도 비율로 비교하지 않는다. 파일 전송 자체는 기다리므로 여유 풀에서 서비스 호출 p95는 거의 같고, DB 연결 점유 구간이 줄었다.

- JDK 21.0.12.1, Spring Boot 3.5.3, Hibernate 6.6.18.Final, HikariCP 6.3.0, PostgreSQL 15.20, Testcontainers 1.21.2.
- macOS aarch64, 논리 CPU 11개, Docker 28.3.2. [환경 기록](evidence/environment.csv).
- 실제 PostgreSQL·JPA·TX 프록시·Hikari를 사용하고, 객체 저장소만 로컬 파일/제어 가능한 비동기 대역으로 교체했다. 실제 AWS 성능 측정이 아니다.
- 풀 5/10, 동시 요청 5/10/20/50, 파일 1바이트, I/O 지연 0/100/1,000/3,000ms. 연결 획득 timeout 3초.
- 혼합 조회는 반복당 50회·100ms 간격·스레드 4개. 호출 메서드 시간이며 HTTP 및 실행기 큐 대기는 제외한다.
- 0ms 저장소·여유 풀에서는 C 호출 p95가 A 19.18ms에서 20.63ms로 증가했다. 상태 관리 비용이 있으며 표본 15회로 미세 차이의 통계적 우열을 주장하지 않는다.
- SQL 계측은 PreparedStatement 실행에 한정한다. 시계 조회 등의 Statement는 빠지므로 전체 SQL 수가 아니다.

[240개 실험 요약·306행](evidence/selected-summary.csv), [요청별 측정 6,606행](evidence/selected-requests.csv), [이전 풀 고갈 실험 집계](evidence/prior-pool-comparison.csv)를 함께 공개한다. 대용량 원시 로그·연결 샘플·중복 소스 사본은 제외했다. 테스트를 재실행하면 로컬에서 다시 생성된다.

## 정합성·동시성·장애 복구 검증

개인 설정·더미 초기화 자료가 없는 공개 스냅샷에서 [93개 회귀·PostgreSQL·제품 검증 재실행](evidence/publication-check.json)도 모두 통과했다. 성능 수치는 기존 측정 자료를 사용했다.

최종 기록은 기준 회귀 33개, 실제 PostgreSQL 기준 18개, 기존 부하 검증 5개, 제품 C 42개, 성능 검증 4개로 **102개 항목, 실패·오류·건너뜀 0개**다. C 42개 중 **1개는 지원 범위 밖의 늦은 PUT에서 고아가 발생함을 확인하는 한계 재현**이다. 통과 개수를 모든 장애 해결의 근거로 해석하지 않는다.

실제 자식 JVM을 PUT 전·후, DB 커밋 후, DELETE claim 후·실행 후, 결과 커밋 전에 종료하는 6개 경계를 검증했다. PostgreSQL과 파일은 남겨 두고 새 프로세스에서 복구했다. lease 만료·재확인 시각은 테스트 SQL로 앞당기며 이 복구 시간은 성능 측정에서 제외한다. 동시 수정 2/5/10개, 수정·삭제 경합, 권한 변경, OSIV, DB commit 실패와 응답 유실, 만료 소유자의 완료 반영, 중복 워커도 검증한다.

## 핵심 코드와 테스트

| 역할 | 상대 경로 |
|---|---|
| 쓰기 Facade·외부 PUT 경계 | [PostServiceImpl.java](../../src/main/java/com/eclipse/domain/post/service/PostServiceImpl.java) |
| DB 전용 prepare/finalize/delete | [PostWriteTransactions.java](../../src/main/java/com/eclipse/domain/post/service/PostWriteTransactions.java) |
| 정리·lease·참조 검사 | [PostFileCleanup.java](../../src/main/java/com/eclipse/domain/post/file/PostFileCleanup.java) |
| 정리 작업 엔티티·시간 정책·워커 | [FileCleanupTask.java](../../src/main/java/com/eclipse/domain/post/file/FileCleanupTask.java) · [FileOperationPolicy.java](../../src/main/java/com/eclipse/domain/post/file/FileOperationPolicy.java) · [FileCleanupWorker.java](../../src/main/java/com/eclipse/domain/post/file/FileCleanupWorker.java) |
| 버전·전체 참조 검사 | [Post.java](../../src/main/java/com/eclipse/domain/post/entity/Post.java) · [PostRepository.java](../../src/main/java/com/eclipse/domain/post/repository/jpa/PostRepository.java) |
| 정확한 객체 키와 삭제 오류 | [S3AsyncService.java](../../src/main/java/com/eclipse/domain/s3/service/S3AsyncService.java) |
| PostgreSQL 동시성·장애 검증 | [TransactionRefactoringTest.java](../../src/test/java/com/eclipse/verification/TransactionRefactoringTest.java) |
| 실제 JVM 종료·복구 | [SplitCrashProbe.java](../../src/test/java/com/eclipse/verification/SplitCrashProbe.java) |
| A/B/C 성능 비교 | [RefactorPerformanceTest.java](../../src/test/java/com/eclipse/verification/RefactorPerformanceTest.java) |
| 기준 PG 검증·풀 고갈 재현 | [PostgresIntegrationTest.java](../../src/test/java/com/eclipse/verification/PostgresIntegrationTest.java) · [PoolExperimentTest.java](../../src/test/java/com/eclipse/verification/PoolExperimentTest.java) |
| 연결 계측·저장소 대역 | [MeasuredDataSource.java](../../src/test/java/com/eclipse/verification/MeasuredDataSource.java) · [ControlledStorage.java](../../src/test/java/com/eclipse/verification/ControlledStorage.java) |
| 초기 재현·회귀 | [consistency 테스트](../../src/test/java/com/eclipse/consistency) |
| 동결한 A 비교 소스 | [baseline](../../src/test/java/com/eclipse/baseline) |

## 실행과 마이그레이션

Java 21과 Docker가 필요하다. 저장소 루트에서 다음과 같이 실행한다. 아래 테스트는 기본 애플리케이션과 실제 AWS를 기동하지 않는다. 필터 없는 기본 `test`에는 기존 애플리케이션 컨텍스트 테스트가 포함되므로 공개 검증은 명시한 대상을 실행한다.

```sh
./gradlew test --tests 'com.eclipse.consistency.*' --rerun-tasks
./gradlew postgresVerification --rerun-tasks
./gradlew transactionTests --rerun-tasks
./gradlew poolExperiments --rerun-tasks
./gradlew transactionPerformance --rerun-tasks
```

이전 A 회귀는 테스트용 동결 구현을 사용한다. 최종 C 제품은 `transactionTests`에서 별도로 검증한다. `transactionPerformance`는 현재 소스의 A/B/C를 다시 비교한다. 각 task의 원시 결과는 Git 제외 경로인 `verification/metrics` 또는 `transaction-refactoring/metrics`, JUnit 결과는 `build/test-results`에 생성된다.

기존 PostgreSQL 스키마에는 [001 버전·저널 SQL](sql/001-post-file-consistency.sql), 이어서 [002 lease·상태 SQL](transaction-refactoring/sql/002-file-operation-leases.sql)을 검토해 적용한다. 구버전 서비스·워커를 모두 중지하고 진행 중 요청을 종료한 뒤 백업·스키마 확인 → SQL → 신버전 기동 순서가 필요하다. **구버전과 rolling 공존은 지원하지 않는다.** 운영 적용은 수행하지 않았다.

공개 설정은 [application.example.yml](../../src/main/resources/application.example.yml)을 `application.yml`로 복사하고 환경변수로 인증정보를 공급한다. `ddl-auto=validate`를 사용한다. Docker Compose의 DB·관리자 비밀번호도 환경변수로 전달한다. 개인 로컬 설정과 더미 초기화 자료는 공개 대상에서 제외했다. 과거 이력의 인증정보 제거·폐기·재발급은 파일 삭제와 별개다.

## Trade-off와 남은 한계

- 업로드 대기 120초+grace 30초, DELETE 대기 30초, 처리 lease 90초, 재확인 간격 5분·보존 1시간이 기본값이다. 상태 관리와 추가 조회·인덱스·보존 공간이 필요하다.
- 원격 PUT 취소를 완전히 보장하지 않는다. **재확인 기간 이후에 완료되는 무제한 늦은 PUT은 고아가 될 수 있다.** 한계 재현 테스트에 명시했다.
- `BLOCKED` 작업, 과거 고아·식별자 불명 객체·객체 버전은 수동 복구/추가 정책이 필요하다. 직접 DB 변경이나 구버전 경로의 키 재채택은 프로토콜을 우회한다.
- 검색 반영은 DB 커밋 이후 best effort다. durable 검색 outbox와 검색 장애 복구는 구현하지 않았다.
- 큰 파일·대규모 JSONB·실제 AWS 네트워크·다중 노드·장기 부하·운영 p99/SLA는 검증하지 않았다. 참조 검사 비용과 요청/메모리 수용량 검증이 남는다.

## 단계별 기술 기록

[초기 구조](01-current-architecture.md) → [실패 재현](02-failure-reproduction.md) → [1차 대안](03-design-decision.md) → [1차 개선](04-improved-architecture.md) → [33개 검증](05-test-results.md) → [PostgreSQL·풀 검증](verification/README.md) → [최종 트랜잭션 분리](transaction-refactoring/README.md).

초기 문서는 당시의 구조와 결과를 보존한 기록이다. 현재 동작·수치·한계 판단은 이 README와 최종 트랜잭션 분리 문서를 기준으로 한다.
