# 게시글 파일 처리

게시글 쓰기는 짧은 DB 트랜잭션에서 준비·확정하고, 업로드와 삭제 I/O는 트랜잭션 밖에서 수행한다.
게시글 변경과 파일 채택·퇴역 기록은 같은 DB 커밋에서 확정한다.
업로드 실패 시 정리 기록을 남기며 워커가 참조 여부·소유권 토큰·lease를 확인해 재시도한다.
`@Version`으로 동시 수정 충돌을 감지하고 HTTP 409로 응답한다.
실패 업로드는 일정 기간 다시 확인하며, 그 기간 이후 완료되는 원격 업로드는 별도 정리가 필요할 수 있다.

## 스키마 적용

구버전 서비스·워커를 모두 중지하고 진행 중 요청 종료와 백업을 확인한 뒤 다음 순서로 적용한다.

1. [001: 게시글 버전과 파일 정리 기록](sql/001-post-file-consistency.sql)
2. [002: 작업 소유권과 lease](sql/002-file-operation-leases.sql)

적용 후 `ddl-auto=validate`로 신버전을 기동한다. 구버전과의 rolling 공존은 지원하지 않는다.

## 테스트

Java 21과 Docker가 필요하다. 아래 명령은 PostgreSQL Testcontainers와 로컬 파일 저장소를 사용하며 실제 AWS·DB 설정을 읽지 않는다.

```sh
./gradlew clean build test --tests 'com.eclipse.consistency.*' fileConsistencyTest
```

삭제 권한 오류로 `BLOCKED` 상태가 된 작업은 원인을 확인하고 수동 복구한다. 검색 반영은 DB 커밋 이후 best effort로 수행한다.
