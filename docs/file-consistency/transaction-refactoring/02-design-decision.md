# 설계 판단

## 경계 선택

클래스 애너테이션만 제거하는 대신, 비트랜잭션 PostServiceImpl 오케스트레이션과 DB 전용 PostWriteTransactions를 분리했다. DB 클래스의 TransactionTemplate은 짧은 루트 TX를 명시하며 REQUIRES_NEW는 사용하지 않는다. 이 조합은 self-invocation이나 테스트의 수동 Bean 구성에도 동일한 경계를 제공한다.

| 방안 | 판단 |
|---|---|
| 별도 @Transactional 서비스 | 외부 프록시 호출 규칙을 지키면 가능. 수동 wiring/self-invocation 오해를 피하려 템플릿을 선택 |
| TransactionTemplate만 한 클래스에 배치 | 가능하지만 파일 I/O가 DB callback 안에 다시 들어갈 위험이 있어 DB 전용 클래스로 분리 |
| 비TX Facade + DB 전용 클래스 + Template | 선정. 외부 I/O와 SQL의 책임을 코드 구조로 구분 |
| 풀 증가 | 개별 점유 시간·추가 연결 요구를 해소하지 못함 |
| 업로드 제한기 | 기존 실험 B로 유지. C 제품에는 도입하지 않음 |

PostServiceImpl 클래스의 readOnly 기본 선언을 없애고 기존 읽기 메서드에만 명시했다. 쓰기 오케스트레이터에는 TX 애너테이션이 없다. 상위 실제 TX 또는 빈 트랜잭션 동기화가 있으면 파일 I/O 전에 거부한다. NOT_SUPPORTED는 상위 연결을 suspend한 채 유지할 수 있어 사용하지 않는다.

초기에는 NEVER를 사용했으나 Spring의 빈 TX 동기화 안에서 비TX JDBC 조회가 리소스를 유지하는 경로가 드러났다. 최상위 프록시 TX도 제거하고 명시적 진입 검사를 둔 이유다. 초기 실패 로그와 XML을 보존했다.

## 최소 상태 머신

| 상태 | 의미 | 다음 전이 |
|---|---|---|
| UPLOADING | 짧은 prepare TX에서 생성한 고유 키와 소유권 | 유효 owner/lease의 finalize에서 행 제거+참조 저장, 중단 시 READY, 만료 후 PROCESSING |
| READY | 채택 불가능한 정리 대상/재확인 대상 | 실행 시각 도달 시 PROCESSING |
| PROCESSING | 정리 워커가 새 token과 lease로 선점 | 성공 후 제거/재확인 READY, 일시 오류 READY, 권한 오류 BLOCKED, 만료 후 새 token 재선점 |
| BLOCKED | 현재 참조 발견 또는 영구 오류 | 자동 실행 제외, 원인 검토 후 수동 복구 |

별도 완료 상태를 추가하지 않는다. 정상 채택은 저널 제거와 Post 저장을 같은 TX로 처리한다. 정리 대상이 된 READY/PROCESSING/BLOCKED는 Post에 채택될 수 없다.

## 소유권과 동시성

- UUID 객체 키를 절대 재사용하지 않는다. 클라이언트의 URL 목록으로 파일 참조를 임의 채택하지 않는다.
- prepare는 권한·Post.version의 값만 반환한다. 관리 엔티티를 TX 밖으로 넘기지 않는다.
- finalize는 새 조회로 존재·권한·version을 확인한다. OSIV가 EntityManager를 유지해도 clear 후 새 상태를 조회한다.
- 업로드 티켓은 id/token/state/lease가 일치할 때만 FOR UPDATE로 잠그고 채택한다. 여러 티켓은 id 순서로 잠근다.
- worker claim과 finalize가 같은 행 잠금을 경쟁한다. worker가 먼저 선점하면 상태/token이 바뀌어 finalize가 실패한다. finalize가 먼저 행을 제거하고 커밋하면 worker에 작업이 보이지 않는다.
- Post @Version은 최종 SQL flush/commit의 경합도 방어한다. 직접 JPA 예외는 Spring의 낙관적 잠금 예외로 정규화해 409 정책을 유지한다.
- worker는 모든 Post의 JSONB 참조를 확인한다. 현재 참조 중이면 BLOCKED로 전환한다. 이후 임의로 READY 객체를 채택하는 경로는 없다. 직접 DB 오염/프로토콜 밖의 참조 삽입은 별도 관리 범위다.

## 시간 예산과 heartbeat를 사용하지 않은 이유

기본 전체 업로드 대기는 120초다. 시작 시각은 prepare 이전의 nanoTime으로 잡고, 파일 읽기와 여러 파일의 모든 기다림이 하나의 예산을 공유한다. prepare의 DB 시각으로 uploadTimeout+grace(30초)까지 lease를 둔다. 다음 PUT 시작 전에도 예산을 검사한다. lease가 만료되면 owner가 살아 있더라도 채택할 수 없다.

따라서 무제한 업로드를 정상 상태로 유지하기 위한 heartbeat는 도입하지 않았다. 120초를 넘는 요청은 실패·복구 대상이다. 설정은 게시글 이미지에만 적용하며 영상 서비스는 바꾸지 않았다. GC/DB 시각 변화 등으로 lease를 잃으면 가용성보다 안전성을 우선해 채택을 거부한다.

DELETE 대기는 30초, 처리 lease는 90초다. claim 후 연결을 반환하고 DELETE하며, 결과는 token과 유효 lease가 맞을 때만 반영한다. lease 만료 뒤 이전 워커의 결과는 무시한다. 늦은 DELETE도 재사용하지 않는 미채택 키를 대상으로 하므로 반복 실행이 안전하다.

## 늦은 PUT 및 응답 유실

future.get의 timeout은 원격 PUT 취소/미저장을 의미하지 않는다. 중단된 신규 업로드 기록에는 verify_until을 남겨 첫 DELETE 성공 후에도 READY로 재확인한다. 기본 재확인 간격은 5분, 유지 기간은 업로드 lease 이후 1시간이다. 이 기간 동안 DELETE 이후 다시 생성된 객체도 반복 정리한다. 기존 교체 파일은 향후 PUT이 없는 키이므로 한 번 성공하면 작업을 제거한다.

재확인 기간이 끝난 뒤 무제한으로 늦게 완료되는 PUT은 해결하지 못한다. 이 한계를 실제 테스트로 확인해 KNOWN_GAP으로 분리했다. 해당 테스트의 통과는 문제 해결이 아니라 한계 재현의 성공이다. 저장소 인벤토리 대조/수명주기 또는 원격 업로드 완료·취소 보장이 추가로 필요하다. 기존 설계에도 있던 무제한 늦은 PUT 구간을 숨기지 않는다.

## 비용과 호환성

추가 컬럼은 owner_token/lease_until/verify_until, 인덱스는 state+lease_until이다. 짧은 SQL 상태 전이와 현재 참조 조회가 늘어난다. 파일 I/O 동안 연결은 없지만 SQL 비용 자체가 0이 되는 것은 아니다. 0ms 저장소 조건의 지연/SQL 수가 악화되면 그대로 기록한다.

HTTP 요청/응답 DTO와 경로는 유지한다. 내부 단독 uploadFilesToS3 helper는 참조 채택을 우회할 수 있어 금지했다. 기존 호출자는 제품 내 create/update뿐이었고 새 private upload 경로로 대체했다. 검색 문서는 DB 안에서 완전히 materialize하고 커밋 후 색인한다. 색인 실패가 커밋된 DB 결과를 실패로 바꾸지 않지만 검색 복구 Outbox는 구현하지 않았다.

## 배포·마이그레이션

기존 001 적용 상태에서 002-file-operation-leases.sql을 검토해 적용한다. READY/BLOCKED·시도 횟수·기존 참조를 보존하고, 구버전 업로드 저널에는 재확인 기간을 부여한다. 실제 PostgreSQL에서 validate까지 검증한다. 운영에는 실행하지 않았다.

**구버전/신버전 rolling 공존은 지원하지 않는다.** 구버전 prepare는 PROCESSING 상태/token을 모르고, 구버전 worker는 재확인 기록을 조기에 제거할 수 있다. 모든 기존 서비스/워커의 진입을 중단하고 진행 요청 종료를 확인한 뒤, 마이그레이션 및 신규 버전 시작이 필요하다. 작업 행을 비우는 배포 절차를 사용하지 않는다. 기본 ddl-auto=validate는 유지했다.
