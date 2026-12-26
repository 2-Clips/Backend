# 개선된 구조

## 코드 책임

- PostServiceImpl: 상위 실제 TX·빈 동기화 거부, prepare → 외부 PUT → finalize, 커밋 뒤 정리/검색 처리.
- PostWriteTransactions: prepare/create/update/delete의 짧은 TransactionTemplate. 존재·권한·version 재검증과 DTO materialize.
- PostFileCleanup: UPLOADING 등록/adopt, READY 등록, claim → 외부 DELETE → complete/fail, 만료 복구.
- FileOperationPolicy: 업로드/삭제 대기 예산, lease, 재확인 기간의 설정·검증.
- FileCleanupTask: 세 신규 컬럼과 lease 인덱스 및 상태 무결성 제약.
- FileCleanupWorker: 기존 스케줄 역할 유지. 오래 열린 외부 TX 없이 recoverDue를 호출.
- PostRepository.referencesMedia: 전체 게시글의 실제 JSONB URL 참조 확인.

## 트랜잭션 경계

| 단계 | TX 안의 처리 | TX 종료 후 |
|---|---|---|
| prepare | 캐시 clear, 사용자/게시글/권한/version 조회, 키·token·lease 기록 | 연결 반환, 파일 읽기·PUT |
| finalize | 재조회, 권한/version/상태/token/lease 확인, 티켓 제거·Post 저장·기존 파일 작업 삽입, flush/commit | 연결 반환, 기존 파일 process 및 검색 색인 |
| 실패 중단 | 내 UPLOADING 티켓만 READY로 조건부 변경 | 연결 반환, 정리 시도. 기록 실패 시 만료 복구 |
| worker claim | FOR UPDATE SKIP LOCKED, 현재 참조 검사, 새 token/lease 저장·commit | 연결 반환, DELETE |
| worker complete/fail | 유효 token/lease의 조건부 결과 반영·commit | 연결 반환. 다음 실행/재선점 가능 |

JPA와 JdbcTemplate은 같은 DataSource/TransactionManager를 쓴다. Post 참조 전환·업로드 저널 제거·이전 파일 작업 삽입은 같은 finalize TX이다. 커밋이 실패하면 저널도 복원된다. 커밋 성공 후에 예외가 관측되더라도 이미 제거된 티켓을 abandon하지 못하므로 현재 파일을 정리하지 않는다.

## 개선 전

```mermaid
sequenceDiagram
    participant C as 클라이언트
    participant B as 백엔드 서버
    participant P as 커넥션 풀
    participant D as 데이터베이스
    participant F as 파일 저장소
    C->>B: 이미지 교체
    B->>P: 본 연결 획득
    B->>D: 기존 게시글 조회
    B->>P: REQUIRES_NEW 추가 연결
    B->>D: 업로드 저널 커밋
    B->>P: 추가 연결 반환
    B->>D: 작업 행 잠금
    B->>F: PUT / join
    Note over P,F: 본 연결·행 잠금 유지
    B->>D: 참조 전환 및 커밋
    B->>P: 완료 콜백의 추가 연결
    B->>F: DELETE / join
    Note over P,F: 본 연결과 정리 연결 유지
    B->>D: 작업 제거 커밋
    B->>P: 연결 반환
    B-->>C: 결과
```

## 개선 후 정상 등록·수정

```mermaid
sequenceDiagram
    participant C as 클라이언트
    participant B as 백엔드 서버
    participant D as 데이터베이스
    participant F as 파일 저장소
    C->>B: 등록 또는 이미지 교체
    B->>D: 짧은 prepare TX 시작
    B->>D: 권한/version 및 UPLOADING 키/token/lease 기록
    B->>D: 커밋
    Note over B,D: 연결 반환
    B->>F: 전체 시간 예산 내 PUT
    Note over B,F: DB 트랜잭션·연결 없음
    F-->>B: 업로드 완료
    B->>D: 짧은 finalize TX 시작
    B->>D: 존재/권한/version 및 티켓 소유권 재검증
    B->>D: 신규 참조 저장 + 업로드 저널 제거
    B->>D: 교체된 파일 READY 작업 삽입
    B->>D: 원자적 커밋
    Note over B,D: 연결 반환
    B->>B: 커밋 이후 정리 시도와 검색 색인
    B-->>C: 기존 DTO 형식의 결과
```

## 개선 후 정리 워커

```mermaid
sequenceDiagram
    participant W as 파일 정리 작업자
    participant D as 데이터베이스
    participant F as 파일 저장소
    W->>D: 짧은 claim TX / SKIP LOCKED
    W->>D: 참조 확인 및 PROCESSING token/lease 커밋
    Note over W,D: 행 잠금 해제·연결 반환
    W->>F: 정확한 키 DELETE
    Note over W,F: DB 연결 없음
    F-->>W: 성공 또는 실패
    W->>D: 짧은 결과 TX
    alt 유효한 현재 token
        W->>D: 성공 제거 또는 READY 재확인/백오프, BLOCKED
    else 만료 또는 다른 워커가 재선점
        Note over W,D: 이전 결과를 반영하지 않음
    end
    W->>D: 커밋 및 연결 반환
```

## 실패 및 재시작 복구

```mermaid
sequenceDiagram
    participant B as 백엔드 서버
    participant D as 데이터베이스
    participant F as 파일 저장소
    participant W as 파일 정리 작업자
    B->>D: UPLOADING 저널 사전 커밋
    B->>F: PUT
    alt 업로드/DB 실패
        B->>D: 소유 티켓을 READY로 전환
    else 업로드 전후 JVM 종료
        Note over B,D: UPLOADING 저널 보존, 만료 뒤 복구 가능
    else 참조 전환 커밋 직후 종료
        Note over D: 신규 참조와 이전 파일 READY가 함께 보존
    end
    W->>D: 만료/실행 시각을 확인해 새 token으로 선점
    W->>F: DELETE
    alt worker가 결과 반영 전에 종료
        Note over W,D: PROCESSING lease 만료 뒤 재선점
    else 결과 저장
        W->>D: token 조건부 결과 반영
    end
    opt 결과 불명 업로드 키
        W->>D: 재확인 기간 내 READY 유지
        W->>F: 늦은 PUT을 반복 정리
    end
    Note over D,F: 재확인 기간 밖의 무제한 지연 PUT은 인벤토리 대조 필요
```

## 실제 계측

단일 요청의 split-lifecycle CSV는 PUT_START/DELETE_START의 thread-bound PID가 -1임을 기록한다. 비교 실험은 모든 C 외부 I/O에서 이 조건을 검사한다. 다른 요청의 짧은 SQL이 동시에 풀을 사용할 수 있으므로 ActiveConnections가 항상 0이어야 한다고 해석하지 않는다.

연결 점유는 BORROW~RETURN으로 직접 측정한다. 행 잠금은 claim/finalize의 짧은 TX에서만 유지한다. 파일 I/O를 수행하는 afterCommit/afterCompletion 콜백은 제품 경로에 더 이상 없다. 커밋 뒤 정리는 오케스트레이터가 TX 종료 결과를 받은 후 실행한다.
