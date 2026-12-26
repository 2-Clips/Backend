> 초기 개선·검증 단계의 기록입니다. 현재 제품 구현·최종 측정은 [종합 README](../README.md)를 참고하세요.

# 트랜잭션 및 물리 커넥션 생명주기

## 분석 범위와 실행 전제

제품 코드는 기존 `fix/post-file-consistency` 상태로 유지했다. 프로젝트에는 별도 DataSource/TransactionManager Bean 선언이 없으며 Spring Boot의 단일 DataSource/JPA 자동 구성에 의존한다. 기본 애플리케이션은 기동하지 않았다. 따라서 실제 배포 환경의 Bean·환경변수 적용 상태를 관측했다고 주장하지 않는다.

검증은 `PgHarness`에서 HikariDataSource → MeasuredDataSource → EntityManagerFactory/JdbcTemplate → JpaTransactionManager를 명시적으로 같은 DataSource에 연결했다. 모든 SQL Repository는 실제 Spring Data JPA다. 외부 검색만 무동작 대역으로 격리하고 파일 저장소는 제어 가능한 로컬 구현을 사용했다. 기본 Hibernate 연결 처리와 Hikari autoCommit=true 조건이며 LazyConnectionDataSourceProxy는 사용하지 않았다.

## 실제 호출과 경계

| 위치 | 논리 TX / 연결 / 잠금 |
|---|---|
| PostServiceImpl.createPost 57행 / updatePost 89행 | Spring 프록시가 쓰기 TX 시작. 실제 연결 획득은 아래 trace로 확인. 첫 멤버/게시글 조회 후 파일 처리 |
| PostServiceImpl.uploadFilesToS3 238행 | 파일별 순차 prepareUpload → PUT future.join. self-invocation이지만 호출자인 create/update의 쓰기 TX가 존재. helper 직접 프록시 호출도 @Transactional |
| PostFileCleanup.prepareUpload 37행 | REQUIRES_NEW가 본 TX의 리소스를 suspend. 본 연결은 풀에 반환되지 않음. 별도 연결로 저널 insert/commit 후 반환, 본 TX 리소스 resume |
| prepareUpload의 lock(id) 43행 | 본 연결의 FOR UPDATE. 워커가 이미 작업을 소비했다면 PUT 이전에 중단. 잠금은 본 TX commit/rollback까지 유지 |
| ControlledStorage.uploadFile / SDK PUT future.join | 외부 I/O 대기 중에도 본 TX·연결·작업 행 잠금 유지. 여러 파일이면 같은 본 연결을 유지하며 이 순서를 반복 |
| PostFileCleanup.adoptUploads 47행 | 본 TX에서 업로드 저널 제거. Post save/flush/commit과 원자적으로 확정/롤백 |
| PostFileCleanup.retire 52행 | 기존 파일 작업 삽입은 본 TX. 커밋 전 다른 연결에서는 작업을 볼 수 없음 |
| Spring beforeCommit → JpaTransactionManager.doCommit | flush 및 물리 commit. save 성공과 구분. PostgreSQL 지연 FK 제약으로 flush 성공 후 commit 실패를 따로 재현 |
| PostFileCleanup.onCompletion 81행 | 제품은 afterCommit을 직접 구현하지 않고 afterCompletion에서 process 호출. 성공/롤백 시 즉시 시도, STATUS_UNKNOWN은 스케줄 복구에 맡김 |
| afterCompletion → process 88행 | 원래 리소스가 아직 정리되기 전 REQUIRES_NEW 실행. **본 연결이 여전히 checkout된 채 추가 연결을 요구**. 커밋 완료와 연결 반환은 같은 시점이 아님 |
| process의 FOR UPDATE SKIP LOCKED 92행 | 별도 연결에서 작업 행을 잠금. 다른 TX 보유 행은 대기하지 않고 건너뜀. 파일 DELETE.join 동안 이 연결·행 잠금 유지 |
| process 종료 | 외부 삭제 후 작업 제거를 commit. 이후 별도 연결 반환. 완료 콜백이 모두 끝난 뒤 본 TX의 리소스 정리 및 본 연결 반환 |
| process 실패 기록 | 실패 TX를 끝낸 뒤 다시 REQUIRES_NEW로 횟수/상태 갱신. 콜백에서라면 여전히 본 연결이 남아 추가 연결 필요 |
| recoverDue 129행 / FileCleanupWorker.recover | 스케줄의 작업 목록 SELECT는 독립적인 짧은 연결 획득/반환. 이어 ID마다 process의 별도 TX. worker.recover 자체에는 장기 외부 TX가 없음 |

원본 코드 행 번호는 이번 검증 중 제품 코드가 바뀌지 않았음을 전제로 한다.

## 계측 방법

MeasuredDataSource는 Hikari getConnection 호출 직전/반환 직후와 Connection.close 완료 시점에 System.nanoTime을 기록한다. PGConnection.getBackendPID로 물리 연결을 식별한다. commit/rollback 및 SQL 실행 구간도 기록하며, PUT/DELETE 시작 시에는 이미 thread-bound된 ConnectionHolder의 PID를 읽는다. 계측을 위해 같은 풀에서 연결을 추가로 빌리지 않는다.

- 획득 대기: getConnection 호출 ~ 성공 반환. 실패 대기도 별도 행으로 남김.
- 점유: 획득 성공 ~ close 완료. ActiveConnections 수치로 역산하지 않음.
- pg_stat_activity/pg_locks: 풀 밖의 모니터 연결로 100ms 주기 조회. 풀 연결의 ApplicationName으로 범위를 제한.
- Hikari Active/Idle/Total/Waiting: 샘플링 관측치. 짧은 순간의 최대치는 놓칠 수 있으므로 절대 최고값으로 해석하지 않음.
- PostgreSQL 행 잠금은 보통 tuple 항목이 pg_locks에 항상 나타나는 것이 아니다. SKIP LOCKED의 독립 연결 동작, relation/transactionid 잠금, idle in transaction 상태를 함께 확인.

`measuredConnectionLifecycleIncludesIoAndCompletionNestedTransaction`은 TX_BODY_ENTER 이전 BORROW, PUT에 연결된 PID, AFTER_COMMIT/AFTER_COMPLETION 뒤 본 연결 RETURN 이전의 추가 BORROW를 검사한다. 세부 순서는 `metrics/lifecycle-*.csv`에 보존한다. `jdbcAndJpaUseSamePhysicalTransaction`은 같은 TX에서 JPA의 pg_backend_pid와 JdbcTemplate의 PID가 같고 변경이 함께 롤백됨을 확인한다.

## 기존 구조 시퀀스

```mermaid
sequenceDiagram
    participant C as 호출자
    participant B as 게시글 서비스 프록시
    participant T as 트랜잭션 관리자
    participant P as 커넥션 풀
    participant D as 데이터베이스
    participant F as 파일 저장소
    C->>B: 이미지 수정
    B->>T: 본 트랜잭션 시작
    T->>P: 본 연결 획득
    B->>D: 게시글 조회
    B->>T: 저널 REQUIRES_NEW
    Note over T,P: 본 TX suspend, 본 연결 checkout 유지
    T->>P: 추가 연결 획득
    T->>D: 업로드 저널 insert/commit
    T->>P: 추가 연결 반환
    Note over B,T: 본 TX resume
    B->>D: 작업 행 FOR UPDATE
    B->>F: PUT 및 join 대기
    Note over P,F: 본 연결·작업 행 잠금 유지
    B->>D: 참조 전환, 저널 제거, 기존 파일 작업 삽입
    T->>D: flush/commit
    T->>B: afterCompletion
    Note over T,P: 본 연결은 아직 반환 전
    B->>T: 정리 REQUIRES_NEW
    T->>P: 추가 연결 획득
    T->>D: FOR UPDATE SKIP LOCKED
    T->>F: 정확한 키 DELETE 및 join 대기
    Note over P,F: 정리 연결·행 잠금 유지
    T->>D: 작업 제거/commit
    T->>P: 정리 연결 반환
    T->>P: 본 연결 반환
    B-->>C: 결과
```

## 재현 가능한 풀 고갈 원인

N개의 본 TX가 풀 N개의 연결을 모두 보유한 뒤 동시에 REQUIRES_NEW로 진입하면 추가 연결이 없다. suspend는 연결 반환이 아니다. 행 잠금 교착과 구분되는 풀 자원 대기이며 Hikari connectionTimeout 이후 일부 요청이 실패하면서 연결이 반환돼 나머지가 진행할 수 있다. 풀=N+1이면 짧은 내부 TX를 순차로 진행시킬 여유가 생기지만 외부 I/O·긴 DELETE·다른 API까지 고려한 근본 해결은 아니다.
