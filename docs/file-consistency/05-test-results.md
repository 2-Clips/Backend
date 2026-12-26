> 초기 개선·검증 단계의 기록입니다. 현재 제품 구현·최종 측정은 [종합 README](README.md)를 참고하세요.

# 실제 검증 결과

2026-12-24 KST 로컬 실행 결과다. 운영 장애 통계나 운영 성능 개선율은 측정하지 않았다.

## 실행 증거

- 개선 전 원본 코드: `logs/before.log`, 8개 특성 테스트 통과. 제품 코드 수정 전에 실행했다.
- 개선 전 스냅샷 확장: `logs/before-expanded.log`, 9개 통과, 개선 전용 12개는 조건부 제외. 기존 결함을 예상하는 테스트이므로 통과가 정합성 확보를 뜻하지 않는다.
- 개선 후 최종: `logs/local-suite.log`, **33개 통과, 실패 0, 오류 0, 건너뜀 0**. `logs/final-xml/`에 JUnit XML을 보존했다.
- 중간 단계: `logs/after.log` 8개, `logs/after-expanded.log` 22개 통과. 최종 결과의 기준은 local-suite.log다.
- 실패 로그 3종은 재현 문서에 원인을 명시했다. 실패한 실행을 성공 로그에 합치지 않았다.

| 테스트 클래스 | 실행 수 | 담당 검증 |
|---|---:|---|
| PostConsistencyTest | 21 | 서비스 프록시 + 실제 JDBC 커밋/롤백, 저장소 장애 대역, 정리·재시도·소유권·경합 |
| PostJpaConsistencyTest | 4 | 실제 엔티티/JPA 저장소의 커밋, 제약 위반 롤백, 동시 수정, 반복 요청 |
| ProcessRecoveryTest | 2 | 별도 JVM Runtime.halt 이후 새 JVM의 영속 작업 복구 |
| S3ExactDeleteTest | 3 | SDK 요청의 정확한 키, 멱등성, HTTP 200 객체별 오류, URL 검증 |
| ConflictResponseTest | 1 | standalone MockMvc 예외 처리의 409와 기존 응답 구조 |
| ImageDeleteBoundaryTest | 2 | 관리 경로 삭제 차단, 루트 파일 정확한 키 삭제 |

## 개선 전후 비교

표의 '고아'는 객체 집합에서 DB 참조 집합을 뺀 결과다. 삭제 실패 시 즉시 0을 보장하지 않고 작업을 남겨 후속 재시도한다.

| 장애 시나리오 | 개선 전 | 개선 후 | 검증 방법 |
|---|---|---|---|
| 정상 등록 | 참조 1/객체 1 | 참조 1/객체 1, 고아 0 | normalCreate |
| DB 저장 실패 | 참조 0/고아 1 | 참조 0/객체 0 | saveFailure |
| DB 커밋 전 단계 실패 | 참조 0/고아 1 | 참조 0/객체 0 | beforeCommit 예외, commitPhaseFailure |
| JDBC commit 호출 실패 | 참조 0/고아 1 | 참조 0/객체 0 | SQLException 주입, connectionCommitFailure |
| 실제 DB 제약 위반 | 별도 실행 안 함 | 기존 제목·참조·파일 복원, 신규 파일 제거 | JPA title 길이 101, 커밋 시 flush 실패 |
| 신규 파일 업로드 실패 | 경로 불일치로 기존 파일 유지 | 기존 파일 유지, 신규 저널 정리 | updateUploadFailure |
| 부분 업로드 실패 | 참조 0/고아 1 | 참조 0/객체 0 | partialUploadFailure |
| 정상 이미지 교체 | 이전 파일 고아 1 | 최종 참조 파일만 유지 | replacement, 실제 JPA 커밋 |
| 기존 파일 삭제 실패 | 삭제 경로 불일치로 올바른 기존 삭제를 호출하지 못함, 고아 1 | DB 수정 성공, 이전 파일과 READY 작업 유지 → 재시도 성공 | oldDeleteFailure, oldDeleteRetryAndDuplicateExecution |
| 롤백 정리 실패 | 정리 시도 자체 없음, 고아 1 | 고아 1과 작업 1 유지 → 워커 재생성 후 정리 | rollbackCleanupFailure, cleanupFailureThenRetryAfterWorkerReconstruction |
| 중복 삭제 작업 | 복구 작업 구조 없음, 별도 검증 안 함 | 같은 작업 두 번 실행해도 현재 파일 보존, 작업 0 | oldDeleteRetryAndDuplicateExecution |
| 권한 오류 403 | 별도 실행 안 함 | BLOCKED 작업 1 보존, 자동 재시도 제외 | permanentPermissionFailureIsBlocked |
| 텍스트만 수정 | 파일 참조를 비우는 코드 확인, 별도 기존 테스트 없음 | 기존 참조·파일 유지 | textOnlyUpdateKeepsImages |
| 게시글 삭제 TX 롤백 | 별도 실행 안 함 | 기존 DB 참조·파일 유지 | deletePostRollbackKeepsFiles |
| 게시글 삭제 커밋 후 저장소 실패 | 파일 삭제 로직 자체 없음 | 작업 유지 후 재시도, 최종 객체 0 | deletePostCommitAndRetry |
| 동시 이미지 수정 | 잠금 부재 확인, 기존 실행 비교 없음 | 성공 1/충돌 1, 최종 참조와 실제 객체 일치 | CyclicBarrier + 실제 JPA @Version |
| 반복 수정 요청 | 별도 실행 안 함 | 서로 다른 UUID 키, 최신 참조 객체만 남음 | repeatedUpdateRequestKeepsOnlyLatestFiles |
| 업로드와 워커 경합 | 작업 구조 없음 | 업로드를 멈춘 상태에서 워커가 잠긴 행을 건너뜀 | workerCannotDeleteActiveUpload |
| 일반 삭제 API의 관리 경로 우회 | prefix 삭제 호출 확인, 기존 실행 비교 없음 | 관리 경로와 빈 키 403, 저장소 호출 없음 | ImageDeleteBoundaryTest |
| 업로드 직후 프로세스 종료 | 별도 실행 안 함 | 종료 후 작업 1/객체 1 → 새 JVM에서 작업 0/객체 0 | halt(23), 임시 파일 DB·저장소 |
| 커밋 직후 프로세스 종료 | 별도 실행 안 함 | 커밋된 정리 작업으로 새 JVM에서 작업 0/객체 0 | afterCommit에서 halt(24) |

## 복구 검증의 의미와 한계

ProcessRecoveryTest는 실제 자식 JVM을 종료하고 새 JVM을 실행한다. 업로드 직후에는 사전 커밋한 저널만 남고, 교체/삭제 커밋 직후에는 참조 제거와 이전 파일 정리 작업이 함께 남는 것을 확인한다. 이 검증은 H2 파일 DB와 임시 파일 저장소를 사용한다. 재시작 probe는 실제 PostFileCleanup과 최소 JDBC refs 스키마를 사용하며 전체 Spring Boot 애플리케이션 재기동 테스트는 아니다. DB와 실제 원격 저장소를 각각 독립 프로세스로 운영하는 환경, 네트워크 지연·응답 유실·늦은 PUT, 서버 전원 차단, 운영 DB 장애 조치까지 검증한 것은 아니다.

PostJpaConsistencyTest는 실제 Post/Member 엔티티와 Hibernate 6.6.18.Final을 사용한다. 동시 수정 두 요청은 업로드 지점의 barrier에서 겹치게 한 뒤, 한 요청의 낙관적 잠금 실패와 최종 파일 집합의 일치를 확인했다. H2 PostgreSQL 모드는 실제 PostgreSQL 엔진과 동일하지 않다. Testcontainers는 도입하지 않았고 해당 엔진·실제 AWS 연동 테스트는 실행하지 않았다.

기존 전체 SpringBootTest는 외부 설정을 사용하므로 실행하지 않았다. JVM agent 경고와 기존 Lombok 기본값 관련 빌드 경고는 남아 있으며 이번 검증 실패는 아니다. 처리량·응답 지연·커넥션 풀 부하 수치를 만들지 않았다.

## 미해결 문제

- 저장소의 지연 PUT이 정리 DELETE 이후 완료되는 구간, 과거 고아 파일, 과거 객체 버전.
- 검색 인덱스와 DB의 정합성 및 낙관적 잠금 패배 요청이 남길 수 있는 검색 문서.
- 영상/Q&A/프로필의 파일 보상 및 비동기 트랜잭션 구조, 일반 루트 이미지의 사용자별 소유권.
- 요청 키 기반 중복 등록 방지, 이미지 일부만 보존·전체 비우기의 명시적 API.
- 장시간 업로드·삭제 중 DB 연결 점유, 동시 REQUIRES_NEW의 풀 고갈, 워커 지표·경보.
- 변경된 SQL의 실제 PostgreSQL 엔진 적용 및 기본 애플리케이션 전체 기동은 미검증. 운영 DB에 실행하지 않음.

기본 ddl-auto는 validate로 변경했으므로 SQL 검토 및 기존 DB 마이그레이션 없이 바로 기동하면 스키마 검증 실패가 발생할 수 있다. 신규 빈 DB 전체 스키마 준비는 별도다.
