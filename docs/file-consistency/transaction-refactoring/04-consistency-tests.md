# 데이터 정합성과 장애 복구 검증

## 기준 구현과 새 제품의 검증 구분

수정 전 테스트 소스는 baseline/src/test 아래에 보존했다. 기존 33개는 구조 의존 부분의 생성 대상만 Locked 기준 클래스로 바꾸고 단언은 유지했다. 기존 PostgreSQL 18개와 부하 검증 5개는 PgHarness의 기본 A 경로를 사용한다. A의 JPA 스키마는 동결한 LockedFileCleanupTask로 구성해 기존 001 마이그레이션의 검증 의미도 유지한다.

이는 기존 구조의 동등성/결함 재현을 유지하는 검증이며 C가 예전의 긴 TX/행 잠금을 유지해야 한다는 뜻이 아니다. C 제품의 같은 비즈니스 불변식은 실제 PostgreSQL의 TransactionRefactoringTest로 검증한다. 테스트 메서드 자동 롤백은 사용하지 않는다. JPA/Repository/TransactionManager는 실제 구현이고 외부 검색·파일 저장소만 격리했다.

최종 실행 건수·성공·실패는 logs/final-results.json과 JUnit XML을 기준으로 한다. 초기 C 35개 중 5개 실패 로그도 보존했고, 수정 후 당시 35개가 통과했다. 이후 실제 Spring wiring, 커밋 응답 유실 및 추가 회귀 조건을 더했다. 실패한 실행을 최종 성공 결과로 대체하지 않는다.

## 최종 실행 집계

| 구분 | 통과 | 실패/오류/건너뜀 |
|---|---:|---|
| 기준 구현·공통 계약 | 33 | 0/0/0 |
| 기준 PostgreSQL | 18 | 0/0/0 |
| 기존 부하 검증 | 5 (96개 반복) | 0/0/0 |
| 최종 제품 C PostgreSQL | 42 | 0/0/0 |
| 최종 C 성능 검증 | 4 (84개 조건) | 0/0/0 |

중간 A/B/C 비교의 4개 메서드(240개 조건)도 통과했다. 최종 선택은 A/B 156개와 C 84개이며 240개/6,606회다. C 42개 중 1개는 재확인 기간 밖의 늦은 PUT 한계 재현이며 해결 보장이 아니다.

## 계약과 장애 시나리오

| 항목 | 새 구조에서 확인하는 불변식/관측 |
|---|---|
| 정상 등록·수정·텍스트 수정 | DTO 형식 유지, 고유 키, 현재 참조=객체. 파일 파트가 없으면 기존 이미지 유지 |
| 신규 등록 DB 저장 실패 | 기존 다른 게시글 보호, 신규 파일만 정리하고 복구 기록 유지 |
| 동일 수정 재시도 | 새 generation의 키를 사용하고 최신 참조 파일만 유지 |
| 상위 실제 TX/빈 동기화 | 첫 파일 I/O와 저널 생성 이전에 거부 |
| Spring Bean 실제 연결 | @PersistenceContext/생성자 주입/서비스 프록시를 실제 최소 컨텍스트로 구성. 쓰기 진입의 실제 TX·동기화 없음 |
| PUT/DELETE 대기 | 단일 요청에서 연결 반환 후 I/O, 모든 C I/O 시작의 bound PID=-1 |
| 초기 권한 없음 | 업로드·저널 생성 안 함 |
| 다중 파일 부분 실패 | 시도하지 않은 키까지 계획에 기록. 기존 참조 유지, 신규 키 모두 복구 대상 |
| PUT 성공 응답 유실 | 실제 객체 생성 후 future 실패. 기존 참조 유지, 신규 객체 정리·재확인 기록 |
| flush 실패 | PostgreSQL title 길이 제약(22001). 실제 commit 실패와 구분 |
| 실제 commit 실패 | trigger+DEFERRABLE FK(23503). flush 이후 commit 실패, 기존 참조 보존 |
| 물리 commit 성공 후 응답 유실 | 채택된 티켓은 이미 제거되어 abandon이 현재 파일을 삭제하지 않음 |
| 업로드 중 worker | 유효 UPLOADING은 선점/삭제하지 않음 |
| 업로드 중 게시글 삭제 | 최종 존재 확인 실패, 새 파일만 복구. 삭제가 커밋된 게시글의 이전 파일은 정당하게 정리 |
| 업로드 중 권한 변경 | version 변경이 없는 author_id 변경도 최종 권한 조회로 차단 |
| OSIV 캐시 | 같은 EntityManager가 남아도 clear 후 version 재조회, 다른 변경을 덮어쓰지 않음 |
| 동시 수정 2/5/10 | 같은 초기 version을 확인. 성공 1, 충돌 N-1, 패배자의 파일만 정리 |
| lease 만료·worker 선점 | 만료/READY/PROCESSING 티켓은 채택 불가. 상태 확인·adopt·Post 저장은 같은 TX |
| 정상 완료와 worker 경쟁 | 살아 있는 업로드는 adopt 가능하고 worker는 건너뜀. 현재 참조 파일 유지 |
| 복수 worker | 유효 PROCESSING의 두 번째 선점 거부, 같은 작업의 DELETE 중복 방지 |
| 처리 lease 만료 | 새 token으로 재선점. 구 token의 성공/실패 결과는 반영하지 않음 |
| 현재 참조 작업 | 전체 Post JSONB 참조가 있으면 BLOCKED, DELETE 안 함 |
| 일시 DELETE 실패 | 커밋된 요청 성공을 유지하고 READY+attempts+백오프 보존 |
| 영구 403 | BLOCKED로 유지해 자동 재시도 제외. 수동 조치가 필요하며 복구 완료라고 기록하지 않음 |
| DELETE 응답 유실 | 실제 삭제 후 실패해도 작업이 남음. 없는 키를 안전하게 재삭제 |
| 결과 저장 commit 실패 | DELETE 후 작업 제거의 지연 FK commit 실패. 작업을 다시 READY로 기록하고 재시도 |
| 게시글 삭제 rollback | 참조·파일 유지, 정리 작업 삽입도 rollback |
| 시간 예산 초과 뒤 늦은 PUT | 첫 DELETE 후 실제 생성된 객체를 재확인 DELETE로 정리 |
| 재확인 기간 이후 PUT | 의도적으로 만료를 앞당긴 한계 재현. orphan=1을 관측. 자동 해결이라고 주장하지 않음 |

## 실제 JVM 종료: 6개 지점

PostgreSQL은 부모 Testcontainers 프로세스에 남고 애플리케이션 자식 JVM만 Runtime.halt로 종료한다. 파일 저장소는 자식과 독립적인 임시 디렉터리다.

| 종료 지점 | exit code | 새 JVM 복구 검증 |
|---|---:|---|
| 업로드 계획 커밋 후 PUT 전 | 22 | UPLOADING 기록으로 미시도 키 정리, 기존 참조 보호 |
| PUT 성공 직후 | 23 | 새 객체 정리, 기존 참조 보호 |
| finalize 물리 commit 직후 | 24 | 새 참조 유지, 이전 파일 READY 작업 정리 |
| worker 선점 commit 직후 | 26 | PROCESSING lease 만료 뒤 새 token으로 재수행 |
| DELETE 성공 직후 | 25 | 남은 PROCESSING을 재선점해 없는 파일 DELETE 반복 |
| 작업 제거 SQL 후 commit 전 | 27 | 미커밋 제거 rollback으로 작업 보존, 재실행 |

부모는 exit code·남은 작업 행을 확인하고, 신규 JVM의 복구 후 실제 디렉터리 파일 집합과 Post URL 참조 집합을 비교한다. lease/재확인 시각은 테스트 SQL로 앞당긴다. 기본 90초/150초/1시간을 실제 기다린 테스트로 표현하지 않는다. JVM 종료와 단순 워커 객체 재생성을 구분한다.

## 마이그레이션

수정 전 스키마에서 기존 Post·READY·BLOCKED·attempts·last_error를 저장하고 002 SQL을 실행했다. 신규 C 구성으로 재개해 데이터 보존·lease 인덱스·Hibernate validate를 확인한다. 기존 001의 검증도 A 18개 안에 보존했다. 실제 배포 DB 이력 전체를 복제한 것은 아니며 운영에는 적용하지 않았다.

## 초기 실패 및 수정

1. 동시 수정 3개 조건에서 수동 JPA factory의 직접 OptimisticLockException이 밖으로 나왔다. 제품 TX 경계에서 Spring 낙관적 잠금 예외로 정규화해 409 경로를 유지했다. 단언을 넓혀 통과시키지 않았다.
2. 최상위 NEVER가 만든 빈 동기화 안의 JDBC 자원 유지 경로 때문에 정상 정리가 지연됐다. 최상위 애너테이션을 제거하고 읽기만 명시, 상위 실제 TX와 빈 동기화는 진입 시 거부한다.
3. ScriptUtils가 DO $$ 블록의 세미콜론을 분리했다. 마이그레이션은 소유한 CHECK를 DROP IF EXISTS/ADD하는 단순 SQL로 바꿨다.

## 재현 명령

```sh
./gradlew test --tests 'com.eclipse.consistency.*' --rerun-tasks
./gradlew postgresVerification -Dverification.output=원하는_별도_절대경로 --rerun-tasks
./gradlew poolExperiments -Dverification.output=원하는_별도_절대경로 --rerun-tasks
./gradlew transactionTests --rerun-tasks
```

기본 전체 SpringBootTest는 외부 설정/더미 초기화를 사용할 수 있어 실행하지 않는다. Testcontainers, Hikari, Hibernate, 실제 SQL 프록시를 사용하는 선택 테스트만 실행한다.

## 보장 범위

지원하는 호출 계약과 상태 프로토콜 안에서 현재 참조의 누락을 막고, rollback/중단 키를 복구 대상으로 유지하며, 정상 업로드를 삭제하지 않는 것을 검증한다. BLOCKED 작업은 의도적으로 남기며 운영 조치가 필요하다. 무제한 지연 PUT, 직접 DB 참조/키 조작, 구버전과의 혼합 배포, 실제 클라우드 장애 조치/전원 차단은 보장하지 않는다. 한계 재현 테스트의 수동 환경 정리를 자동 복구 성공으로 계산하지 않는다.
