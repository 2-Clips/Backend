> 초기 개선·검증 단계의 기록입니다. 현재 제품 구현·최종 측정은 [종합 README](README.md)를 참고하세요.

# 처리 시퀀스

## 개선 전 정상 처리

```mermaid
sequenceDiagram
    participant C as 클라이언트
    participant B as 백엔드 서버
    participant D as 데이터베이스
    participant F as 파일 저장소
    C->>B: 게시글 등록 및 이미지
    B->>D: 트랜잭션 시작, 작성자 조회
    B->>F: 파일 업로드
    F-->>B: URL 목록
    B->>D: 게시글과 URL 저장
    Note over B,D: save 성공은 commit 성공과 다름
    B->>D: 커밋
    D-->>B: 성공
    B-->>C: 등록 결과
```

## 개선 전 장애 발생

```mermaid
sequenceDiagram
    participant C as 클라이언트
    participant B as 백엔드 서버
    participant D as 데이터베이스
    participant F as 파일 저장소
    C->>B: 게시글 등록 및 이미지
    B->>D: 트랜잭션 시작
    B->>F: 파일 업로드
    F-->>B: 업로드 성공
    B->>D: 게시글 저장 또는 커밋
    D-->>B: 실패 및 롤백
    Note over D,F: 참조는 없고 파일만 남음
    B-->>C: 오류 응답
    Note over B,F: 파일 정리 또는 재시도 기록 없음
```

## 개선 후 정상 수정

```mermaid
sequenceDiagram
    participant C as 클라이언트
    participant B as 백엔드 서버
    participant D as 데이터베이스
    participant F as 파일 저장소
    participant W as 파일 정리 작업자
    C->>B: 게시글 이미지 교체
    B->>D: 본 트랜잭션 시작, 기존 참조 조회
    B->>D: 별도 트랜잭션으로 신규 키 정리 의도 커밋
    B->>D: 본 트랜잭션에서 정리 행 잠금
    B->>F: 새 UUID 키로 업로드
    F-->>B: 성공
    Note over B,F: 기존 파일 유지
    B->>D: 신규 참조 저장 + 신규 정리 의도 제거
    B->>D: 기존 파일 정리 작업 삽입
    B->>D: 버전 확인 후 커밋
    D-->>B: 성공
    B->>W: 완료 콜백으로 즉시 처리 시도
    W->>D: 별도 트랜잭션, 작업 잠금 및 현재 참조 확인
    W->>F: 기존 정확한 키 삭제
    F-->>W: 성공
    W->>D: 정리 작업 제거 및 커밋
    B-->>C: 수정 결과
```

## 개선 후 장애 복구

```mermaid
sequenceDiagram
    participant C as 클라이언트
    participant B as 백엔드 서버
    participant D as 데이터베이스
    participant F as 파일 저장소
    participant W as 파일 정리 작업자
    C->>B: 이미지 교체
    B->>D: 신규 업로드 정리 의도 별도 커밋
    B->>D: 본 트랜잭션에서 작업 행 잠금
    B->>F: 신규 파일 업로드
    F-->>B: 성공
    alt DB 저장 또는 커밋 실패
        B->>D: 본 트랜잭션 롤백
        Note over D,F: 기존 참조와 기존 파일 유지, 신규 정리 의도 유지
    else 업로드 직후 프로세스 종료
        Note over B,D: DB 연결 종료로 본 트랜잭션 롤백 및 잠금 해제
        Note over D: 사전 커밋한 정리 의도 보존
    else 참조 전환 커밋 직후 프로세스 종료
        Note over D: 신규 참조와 기존 파일 정리 작업 보존
    end
    W->>D: 재시작 후 미완료 작업 조회 및 잠금
    W->>D: 현재 참조 확인
    W->>F: 미사용 대상의 정확한 키 삭제
    alt 일시 삭제 실패
        F-->>W: 실패
        W->>D: 시도 횟수 및 다음 실행 시각 저장
        Note over W: 후속 스케줄에서 재시도
    else 삭제 성공 또는 이미 없음
        F-->>W: 성공
        W->>D: 작업 제거 및 커밋
    end
    Note over B,F: 응답 유실 후 늦은 PUT 완료는 별도 인벤토리 대조 필요
```
