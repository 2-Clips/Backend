> 초기 개선·검증 단계의 기록입니다. 현재 제품 구현·최종 측정은 [종합 README](README.md)를 참고하세요.

# 장애 재현

이 문서는 운영 중 경험한 장애가 아니라 로컬 장애 주입 결과다. Java 21, Gradle 8.14.3, JUnit 5, Mockito, H2 2.3.232를 사용했다. AWS 자격 증명과 프로젝트 application.yml을 읽어 애플리케이션을 시작하지 않는다. 파일 저장소는 메모리 Set 또는 임시 디렉터리다. DB는 테스트별 메모리 DB와 프로세스 종료 검증용 임시 파일 DB다.

## 실행

Backend에서 실행한다.

```sh
# 변경 전 코드 스냅샷으로 비교 재현
./gradlew test --tests '*PostConsistencyTest' -Dconsistency.improved=false --rerun-tasks
# 개선된 로컬 검증 전체
./gradlew test --tests 'com.eclipse.consistency.*' --rerun-tasks
```

전체 `./gradlew test`에는 기존 `EclipseApplicationTests.contextLoads`가 포함되어 운영 설정·외부 서비스·더미 초기화 가능성이 있으므로 이번에는 실행하지 않았다. 선택한 테스트는 Spring Boot 자동 구성을 사용하지 않는다.

## 개선 전 증거

제품 코드 변경 전에 실행한 8개 테스트의 원본 출력은 `logs/before.log`다. 테스트 통과는 정상 정합성을 뜻하는 것이 아니라 기존 결함에 대한 예상이 맞았다는 뜻이다. 이후 같은 코드를 테스트 스냅샷으로 보존하고 JDBC Connection.commit 예외 시나리오까지 확장한 결과는 `logs/before-expanded.log`에 있다. 개선 전 스냅샷 실행에서 개선 전용 검증은 의도적으로 건너뛴다.

- 정상 등록: DB 참조 1, 객체 1, 고아/누락 0.
- 저장 실패: `PostRepository.save`에서 RuntimeException, 참조 0, 객체 1, 고아 1.
- 커밋 전 단계 실패: beforeCommit 예외로 실제 JDBC 롤백, 참조 0, 객체 1.
- Connection.commit 실패: JDBC 프록시가 커밋 호출에 SQLException을 주입. TransactionSystemException이 전달되고 실제 H2 트랜잭션이 롤백. 참조 0, 객체 1. DB 엔진의 지연 제약 위반을 재현한 것은 아니다.
- 신규 업로드 실패: future 실패, 기존 참조/객체 유지. 삭제 경로 불일치로 실제 기존 파일을 지우지 않았다.
- 부분 업로드 실패: 첫 업로드 성공·두 번째 실패, 참조 0, 객체 1.
- 정상 교체: 참조는 신규 URL, 이전 객체가 남아 고아 1.
- 삭제 실패 주입: 기존 코드는 올바른 이전 키를 조회하지 못하므로 deleteFiles 호출까지 도달하지 않는다. 결과는 고아 1이며 '기존 코드가 DB 커밋 후 삭제 실패를 처리했다'는 뜻이 아니다.
- 정리 실패 주입: DB 저장 실패와 삭제 실패 조건을 함께 설정. 기존 코드는 정리를 시도하지 않아 객체 1이 남았다.

각 `SNAPSHOT`에 DB 참조, 실제 객체, 차집합 orphan, missing이 기록된다. SQL refs 테이블은 Post 저장소 대역이 서비스 트랜잭션 안에서 갱신하며 테스트 자동 롤백을 사용하지 않는다. SQL 커밋/롤백은 실제이고 Post 저장소는 대역이다. 실제 엔티티 및 JPA의 검증은 `PostJpaConsistencyTest`가 별도로 담당한다.

## 테스트 작성 중 실패도 보존

- `after-initial-compile-failure.log`: 기존 서비스 스냅샷의 Lombok 테스트 의존성 부재. 생성자·로거를 수동으로 전개해 해결.
- `after-fixture-failure.log`: Mockito when 재설정 중 이전 Answer가 실행되어 빈 키 객체를 만드는 테스트 대역 오류. doAnswer/doThrow로 해결.
- `crash-initial-failure.log`: H2 기본 지연 쓰기 상태에서 Runtime.halt 직전 커밋 기록이 남지 않음. 파일 DB에 WRITE_DELAY=0을 설정해 DB의 커밋 내구성 전제를 명시.

최종 성공 로그와 중간 실패 로그를 구분한다. 미실행 항목을 성공으로 간주하지 않는다.
