> 초기 개선·검증 단계의 기록입니다. 현재 제품 구현·최종 측정은 [종합 README](../README.md)를 참고하세요.

# 추가 검증 안내

기존 33개 테스트와 제품 소스는 유지하고 실제 PostgreSQL 및 HikariCP 검증을 추가했다. 기존 문서/로그를 덮어쓰지 않고 이 디렉터리에 증거를 분리했다. 원격 push·운영 접속은 수행하지 않았다.

- [트랜잭션·연결 생명주기](01-transaction-analysis.md)
- [PostgreSQL 통합 검증](02-postgresql-integration.md)
- [커넥션 풀 실험 결과](03-connection-pool-results.md)
- [설계 비교와 제품 유지 판단](04-design-comparison.md)
- [검증 사실 기반 포트폴리오](05-portfolio-summary.md)

## 실행 방법

Backend에서 Java 21과 로컬 Docker가 준비된 상태로 실행한다. 기본 애플리케이션 및 프로젝트 compose를 실행할 필요가 없다.

```sh
# 기존 검증
./gradlew test --tests 'com.eclipse.consistency.*' --rerun-tasks
# PostgreSQL 정합성·실제 잠금·마이그레이션·프로세스 복구
./gradlew postgresVerification --rerun-tasks
# 반복 부하 실험: 수 분 소요, 매번 새 측정 디렉터리 생성
./gradlew poolExperiments --rerun-tasks
# 강제 풀 고갈만 재현
./gradlew poolExperiments --tests '*PoolExperimentTest.forcedRequiresNewExhaustionAndPoolSizeComparison' --rerun-tasks
# 기준군/진입 제한기 비교만 실행
./gradlew poolExperiments --tests '*PoolExperimentTest.admissionGateComparedWithUnchangedProduct' --rerun-tasks
# 데이터 집계: 해당 실행이 종료된 뒤 디렉터리를 지정
python3 docs/file-consistency/verification/scripts/summarize_metrics.py docs/file-consistency/verification/metrics/run-실행시각
```

## 증거 파일

아래는 로컬 재실행 시 생성되는 원시 자료 목록이다. 공개 자료는 [선별 증거](../evidence/README.md)에 있다.

- logs/baseline-33.log, baseline-xml/: 작업 시작 시 기존 테스트 33개.
- logs/baseline-hashes.json: 기존 문서·로그·제품 코드의 시작 시점 해시.
- logs/postgresql-initial.log, postgresql-initial-xml/: 최초 16개 PostgreSQL 검증.
- logs/postgresql-final.log, postgresql-final-xml/: 생명주기·실험용 제한기 추가 후 18개 검증.
- logs/pool-initial.log, pool-initial-xml/: 초기 반복 측정. 풀 워밍업만 적용, 획득 오류를 합산. 이 결과도 삭제하지 않음.
- logs/pool-final.log, pool-final-xml/: 서비스 워밍업 분리, 획득 타임아웃 구분, 외부 삭제 실패 계수, 삭제 포화 3초 조건을 추가한 최종 측정.
- metrics/run-UTC시각/: 매 실행 원본 CSV. 최종 비교 수치는 03 문서에 명시한 한 실행만 사용.
- metrics/lifecycle-UUID.csv: 논리 콜백·물리 연결의 세부 순서. nanoTime은 같은 JVM 내부 순서 비교용.
- logs/regression-final.log 및 regression-final-xml/: 작업 종료 전 기존 테스트 재검증.
- logs/postgresql-regression.log 및 postgresql-regression-xml/: 종료 전 PostgreSQL 재검증.
- logs/pg-crash-*.log: 마지막 재검증에서 관측한 자식 JVM 종료 코드와 원본 로그.
- logs/integrity-check.json: 기존 파일 보존 확인.

성공 테스트 안의 의도적인 SQL 오류와 연결 타임아웃은 장애 재현 결과다. 테스트 자체의 실패, 서비스 요청 실패, 파일 저장소 삭제 실패를 각각 구분한다. p99는 작은 표본에서 계산한 관측 순위값이며 운영 SLA나 안정적인 꼬리 지연 추정치가 아니다.

## 변경 범위

이번 후속 작업에서 제품 코드는 수정하지 않았다. build.gradle에 선택 실행용 postgresVerification/poolExperiments 태스크와 기본 test의 PostgreSQL 태그 제외를 추가했다. 신규 Java 코드는 src/test/java/com/eclipse/verification에만 있다. 테스트 설정은 PgHarness/PostgresVerificationBase에서 명시적으로 구성한다. AdmissionGate는 실험용이며 제품 기능으로 활성화되지 않는다.
