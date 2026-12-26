> 초기 개선·검증 단계의 기록입니다. 현재 제품 구현·최종 측정은 [종합 README](README.md)를 참고하세요.

# 개선 구조

## 코드 구성

| 파일 | 역할 |
|---|---|
| `PostServiceImpl` | UUID 객체 키, 순차 업로드, 기존 파일 보존, 본 트랜잭션의 참조 전환과 정리 작업 등록 |
| `PostFileCleanup` | 별도 TX의 업로드 저널, 본 TX의 adopt/retire, 트랜잭션 완료 후 즉시 시도, 재시도와 복구 |
| `FileCleanupTask` | 스키마 매핑. 상태 변경은 JdbcTemplate이 같은 DataSource의 TX에 참여 |
| `FileCleanupWorker` | 기본 60초 주기, READY 작업 100개씩 조회 |
| `Post.version` | JPA 낙관적 잠금. 동시 갱신의 패배자는 업로드를 보상 |
| `S3AsyncService` | 완전한 객체 키 추출·소유 폴더/호스트 검증, 객체별 삭제 오류 확인 |
| `ImageAsyncController` | 관리 경로/빈 키의 직접 삭제를 403으로 차단, 루트 파일만 정확한 키로 삭제 |
| `GlobalExceptionHandler` / `ErrorCode` | 낙관적 잠금 실패를 기존 응답 구조의 HTTP 409 / POST4091로 전달 |

## 등록

1. 요청 스레드의 쓰기 TX에서 멤버를 확인한다.
2. 각 파일에 대해 `post_images/{s3Id}/{UUID}` 키를 생성한다. 원본 이름이나 밀리초 시각으로 키를 만들지 않는다.
3. `prepareUpload`: REQUIRES_NEW로 READY 작업을 먼저 커밋한다. 본 TX에서 작업 행을 잠근 뒤에만 PUT한다.
4. 파일을 순차 업로드한다. 동기 예외, 파일 읽기 예외, future 실패가 나면 본 TX가 롤백되고 업로드 저널이 남는다. 실패한 PUT도 저장소에 실제 반영되었을 수 있어 삭제 대상으로 추적한다.
5. `adoptUploads`: 저널 제거와 게시글 참조 저장을 본 TX로 묶는다. 저널 제거가 save보다 먼저 호출되어도 같은 TX이므로 DB 실패 시 저널은 복원된다.
6. Spring 프록시가 커밋한다. 롤백 시 남은 저널을 완료 콜백이 즉시 정리한다. 프로세스가 죽으면 워커가 이어받는다.

## 수정·삭제

수정은 기존 참조를 복사한 뒤 신규 파일을 업로드하고 mediaItems를 교체한다. 기존 URL의 `retire` 작업은 참조 전환과 같은 TX에 삽입하므로 커밋 이전에 워커에 노출되지 않는다. 커밋 성공 후에만 삭제 가능하다. 롤백되면 이전 참조와 파일이 유지되고 신규 업로드 저널만 남는다.

파일 파트가 없거나 빈 목록인 텍스트 수정은 기존 이미지를 유지한다. 이전 구현의 '파일 미첨부 시 전체 이미지 비우기' 동작을 의도적으로 바꿨다. 기존 URL 중 일부를 선택 보존하거나 명시적으로 전체 이미지를 비우는 별도 API는 추가하지 않았다. 첨부된 신규 파일은 전체 교체로 처리하며 DTO의 임의 URL 목록을 신뢰하지 않는다.

게시글 삭제는 DB 삭제와 retire 삽입을 같은 TX로 처리한다. FK 없는 post_id를 사용해 게시글 삭제 후에도 정리 작업이 남게 한다. DB 롤백 시 정리 삽입도 롤백된다.

## 재시도·멱등성·경합

- 완료 콜백은 작업 ID만 사용하고 실제 처리는 TransactionTemplate(REQUIRES_NEW)로 실행한다. self-invocation에 의존하지 않는다.
- 워커는 작업 행을 `FOR UPDATE SKIP LOCKED`로 잠근다. 업로드 중이거나 다른 워커가 보유한 행은 건너뛴다.
- 준비 단계에서는 본 TX가 작업 행을 잠근다. 워커가 먼저 소비했다면 업로드를 시작하지 않는다.
- URL은 설정된 버킷 호스트와 소유 게시글 s3Id 폴더를 확인한다. prefix 검색·prefix 삭제·버전 전체 삭제는 하지 않는다. 키가 UUID이므로 새 업로드가 과거 키를 덮어쓰지 않는다.
- 교체 파일은 삭제 전 해당 게시글의 현재 mediaItems에 없는지 재확인한다. 현재 참조 중이면 1시간 뒤로 미룬다.
- 동일 작업 ID 중복 실행은 행이 없으면 끝난다. 객체가 없어도 정확한 키 DELETE는 안전하다. 서로 다른 작업 ID가 같은 이전 키를 가리켜도 반복 삭제는 안전하다.
- 일시 실패는 60, 120, 240초 등 지수 지연으로 최대 3,600초 간격까지 재시도한다. 시도 횟수는 영속화한다.
- 400/401/403은 BLOCKED로 남겨 자동 반복을 멈춘다. HTTP 200의 AccessDenied 항목도 403 실패로 취급한다. 그 외 객체별 오류는 500 실패로 재시도한다.
- 정리 실패와 실패 기록 실패를 잡아 이미 커밋된 게시글 요청을 실패로 바꾸지 않는다. DB 실패 기록 자체가 실패하면 기존 작업을 유지하고 다음 주기에 다시 시도한다.
- 작업 조회 실패는 로그를 남기며 다음 스케줄에 다시 조회한다. 지표/알림 연동은 미구현이다.

일반 이미지 삭제 API는 게시글 파일 경로를 직접 삭제할 수 없도록 제한했다. 이 API에서 생성한 루트 파일의 정확한 키 삭제만 허용한다. 기존 prefix 삭제를 요청하던 호출은 지원하지 않는다. 루트 파일의 사용자별 소유권 관리까지 추가한 것은 아니다.

## 핵심 코드와 불변식

현재 `PostServiceImpl.uploadFilesToS3`의 핵심 순서는 다음과 같다.

```java
String key = "post_images/" + s3Id + "/" + UUID.randomUUID();
taskIds.add(fileCleanup.prepareUpload(key)); // 별도 TX에 먼저 기록, 본 TX에서 잠금
urls.add(s3AsyncService.uploadFile(key, file.getBytes(), file.getContentType()).join());
// 모든 파일 성공 뒤 본 TX에서 저널 제거. 이후 DB save/commit 실패 시 제거도 롤백된다.
fileCleanup.adoptUploads(taskIds);
```

`PostFileCleanup.prepareUpload`는 37행, adoptUploads는 47행, retire는 52행, 완료 콜백은 81행, process는 88행, recoverDue는 129행이다. 파일 삭제는 별도 TX에서 행을 잠그고 수행하며, 성공 후 작업 제거까지 같은 TX로 묶는다. 외부 DELETE 성공 후 작업 제거 커밋이 실패해도 작업이 남아 멱등 삭제로 회복할 수 있다. 이 마지막 DB 실패 구간 자체의 장애 주입 테스트는 별도 작성하지 않았다.

## 스키마와 실행 전제

기본 application.yml의 파괴적인 ddl-auto=create를 `${JPA_DDL_AUTO:validate}`로 변경했다. 기존 데이터와 정리 작업을 재시작 후 보존하기 위한 필수 변경이다. 기본값으로 새 DB를 자동 생성하지 않는다. 기존 DB는 `sql/001-post-file-consistency.sql`을 검토해 적용하고 재시작해야 한다. 이 작업에서는 운영 또는 프로젝트 기본 DB에 SQL을 실행하지 않았다.

SQL은 기존 Post 버전값을 0으로 채우고 정리 테이블과 조회 인덱스를 준비한다. 전체 프로젝트의 빈 DB용 최초 스키마 마이그레이션은 포함하지 않는다. 로컬 JPA 통합 테스트는 별도의 임시 H2 스키마를 create-drop으로 생성한다. 강제 종료 테스트는 별도 파일 DB와 WRITE_DELAY=0을 사용한다.

운영 점검에는 다음 조회를 활용할 수 있다. 아래 SQL 역시 자동 실행하지 않았다.

```sql
SELECT id, post_id, attempts, state, next_attempt_at, last_error
FROM file_cleanup_task ORDER BY next_attempt_at;
-- BLOCKED 원인을 수정하고 대상 키/참조를 검토한 후, 지정한 작업만 재개:
-- UPDATE file_cleanup_task SET state='READY', next_attempt_at=CURRENT_TIMESTAMP WHERE id=:검토한_ID;
```

## 남는 제한

업로드와 삭제 동안 DB 연결과 행 잠금을 유지한다. REQUIRES_NEW 때문에 동시 요청 수보다 충분한 커넥션 풀 여유가 필요하며, 풀 고갈 및 긴 업로드에 대한 부하 검증은 수행하지 않았다. 기본 단일 DB 트랜잭션 매니저와 동일 DataSource를 전제로 한다. 업로드는 병렬에서 순차로 바뀌었으며 처리량 개선을 주장하지 않는다. 요청 재시도에 대한 파일 안전성은 키 비재사용으로 확보하지만 게시글 생성의 exactly-once나 요청 키 기반 중복 방지는 제공하지 않는다.

저널보다 늦게 완료되는 모호한 PUT, 과거부터 남은 고아, 저장소 과거 버전, 검색 인덱스 불일치, 다른 기능의 파일 복구는 해결하지 않는다. 일반 루트 이미지 API의 사용자별 소유권, 수동 DB 변경·URL 공유/직접 참조 삽입은 현재 소유권 프로토콜 밖이다. 기존 s3Id 누락·외부 URL·소유권 검증 실패 파일은 오삭제를 피하기 위해 자동 정리에서 제외되고 로그를 남긴다.
