# 트랜잭션 경계 분리

[종합 README](../README.md) · [공개 측정 자료](../evidence/README.md)

이 문서의 logs/metrics/baseline 경로는 당시 로컬 산출물 위치이며 Git 공개 대상이 아니다. 공개용 집계·요청별 자료는 위 링크에 선별했다. 설정 공개 방식은 종합 README를 따른다.

작업 브랜치: `fix/post-file-transactions`. 시작 상태의 미커밋 변경과 기존 문서/로그를 보존했다. 운영 리소스 접근·원격 push 없이 제품 수정, PostgreSQL 장애 검증, 비교 실험을 수행했다.

- [문제와 보존한 기준](01-problem.md)
- [설계 결정·상태·시간 예산·배포 전제](02-design-decision.md)
- [구조와 시퀀스 다이어그램](03-architecture.md)
- [정합성·실제 JVM 복구](04-consistency-tests.md)
- [240개 동일 입력 성능 비교](05-performance.md)
- [포트폴리오·면접 질문 10개](06-portfolio.md)
- [검토용 002 마이그레이션](sql/002-file-operation-leases.sql)

## 제품 변경 목록

- `PostServiceImpl`: 쓰기 Facade의 TX 제거, 상위 TX/빈 동기화 거부, 제한된 PUT 대기, 커밋 이후 정리/색인.
- `PostWriteTransactions`(신규): 짧은 prepare/finalize/delete, OSIV clear와 권한/version 재조회, 응답 materialize.
- `PostFileCleanup`: 상태/token/lease 기반 claim·외부 DELETE·조건부 결과 반영, 실패 업로드 재확인.
- `FileOperationPolicy`(신규): 업로드 120초+grace 30초, DELETE 30초, 처리 lease 90초, 재확인 간격 5분/유지 기간 1시간 기본값.
- `FileCleanupTask`: owner_token/lease_until/verify_until, lease 인덱스와 상태 CHECK.
- `PostRepository`: 전체 Post JSONB 참조 검사.

FileCleanupWorker의 스케줄 역할, Post @Version, S3 정확한 키 삭제와 API 삭제 경계는 유지했다. 기본 application.yml과 풀 크기는 바꾸지 않았다. 기존 조회의 TX 의미는 메서드 수준으로 보존했다.

## 실행

Java 21, Docker, Backend 작업 디렉터리를 사용한다. 전체 기본 애플리케이션과 운영 설정은 기동하지 않는다.

```sh
./gradlew test --tests 'com.eclipse.consistency.*' --rerun-tasks
./gradlew postgresVerification -Dverification.output=별도_절대경로 --rerun-tasks
./gradlew poolExperiments -Dverification.output=별도_절대경로 --rerun-tasks
./gradlew transactionTests --rerun-tasks
./gradlew transactionPerformance --rerun-tasks
# C만 마지막 제품 소스로 재측정
./gradlew transactionPerformance -Drefactor.modes=C_SPLIT --rerun-tasks
```

기존 33/18/5는 구조에 결합된 기준 검증을 동결 A로 실행한다. 기존 단언을 삭제/완화하지 않았다. C 제품의 불변식은 새 실제 PostgreSQL 회귀로 검증한다. `logs/final-results.json`의 최종 JUnit 집계를 확인한다. 알려진 한계 재현도 통과 항목에 포함되므로 04의 판정을 함께 읽는다.

## 최종 확인

기준 33개·PostgreSQL 18개·부하 5개, 제품 C 42개, 비교 검증 4개가 각각 실패/오류/건너뜀 0으로 통과했다. C의 한계 재현 1개를 별도 구분한다. 최종 비교는 240개 조건/6,606회이며 기존 문서·로그와 application.yml을 보존했다. 종료 전 기준 재실행은 regression-baseline-33/18 로그에 있다.

## 원본과 버전

`baseline/`은 제품 변경 전 소스/테스트/해시다. `baseline/intermediate-c/`는 빈 동기화 진입까지 거부하기 전의 중간 cleanup 코드이며 최종 제품이 아니다.

- `logs/baseline-33.log`, `baseline-adapter-check.log`: 시작 상태와 동결 어댑터의 기존 33개.
- `logs/baseline-postgresql-18.log`: 동결 어댑터의 기존 PostgreSQL 18개.
- `logs/baseline-load-5.log`: 원래 부하 5개/96개 반복의 기준 회귀.
- `logs/consistency-initial.log`, `initial-failure-xml/`: 초기 실패 5개와 원인.
- `logs/consistency-fixed.log`: 당시 35개 통과.
- `logs/consistency-final.log`: 추가 경계 검증 후 41개 통과.
- `logs/consistency-regression.log`: 순차 재시도를 더한 최종 제품 회귀.
- `logs/performance-comparison.log`: A/B/중간 C 240개, 16m30s.
- `logs/performance-final-c.log`: 최종 C 84개, 4m. 최종 source-state.json과 현재 소스 일치.
- `metrics/selected-*.csv`, `aggregate-comparison.*`: A/B와 마지막 C만 선택. 중간 C를 섞지 않음.
- `logs/*-xml/`: 각 실행의 JUnit XML 복사본.
- `logs/split-crash-*.log`: 실제 자식 JVM의 exit code와 실행 출력.

```sh
python3 docs/file-consistency/transaction-refactoring/scripts/summarize_comparison.py \
 docs/file-consistency/transaction-refactoring/metrics/run-2026-12-25T07-26-51.784751Z \
 docs/file-consistency/transaction-refactoring/metrics/run-2026-12-25T07-46-48.451443Z
```

## 배포 전제와 남은 범위

기존 001 적용 후 002를 검토해 적용해야 한다. 구버전 서비스/worker와의 rolling 공존은 안전하지 않아 중지·진행 요청 종료 확인·마이그레이션·신규 기동 순서를 요구한다. 운영 DB에는 실행하지 않았다.

재확인 기간 이후의 무제한 늦은 PUT, BLOCKED 수동 복구, 과거 고아/식별자 불명 파일/객체 버전/검색 복구는 남는다. 직접 DB나 구버전 경로로 키를 재채택하면 상태 프로토콜을 우회하므로 지원하지 않는다. 실제 HTTP·운영 p99·큰 파일/JSONB·다중 노드는 미검증이다.
