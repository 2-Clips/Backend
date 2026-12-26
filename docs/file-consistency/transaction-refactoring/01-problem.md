# 문제와 비교 기준

## 보존한 상태

시작 브랜치 `fix/post-file-consistency`의 미커밋 변경을 유지한 채 `fix/post-file-transactions`를 생성했다. HEAD는 a771689915a7ed4b6031a0cc0f437d92548b68b6이다. 기존 변경을 reset/stash/commit하거나 원격 push하지 않았다.

`baseline/`에 수정 전 제품 코드·테스트·build.gradle을 경로 그대로 복사했다. `baseline/preserved-hashes.json`은 기존 문서·로그·제품 코드·기본 설정의 시작 시점 해시다. 기존 문서/측정 원본은 덮어쓰지 않는다. 비교용 LockedPostServiceImpl/LockedPostFileCleanup/LockedFileCleanupTask는 테스트 소스이며 원본 구조를 동결한다. 이름·생성자·로거 전개만 변경했다.

## 확인한 기존 수치

기존 verification의 원본 aggregate.json을 읽어 `baseline/prior-measurement-evidence.json`으로 출처와 수치를 기록했다.

- 기존 테스트 33개, PostgreSQL 18개, 부하 검증 메서드 5개 통과.
- 반복 실험 96개, 서비스/워커 호출 2,355회.
- 풀/동시 요청 5/5·10/10·10/20에서 추가 연결 획득 타임아웃.
- 조회 p95 15.555083ms → 업로드 10개·PUT 3초 병행 시 2,723.335291ms.
- 업로드 20개·PUT 1초에서 기준군 13/60 성공, 진입 제한 4개는 60/60 성공.
- 이때 전체 시도 업로드 p95는 4,057.396166ms → 5,152.617750ms. 제한 대기 시간이 포함된다.

이 수치는 과거 실행의 사실이며 이번 결과와 합산하거나 이번 측정값처럼 재사용하지 않는다.

## 실제 병목

수정 전 PostServiceImpl의 클래스 기본 TX는 readOnly이며 등록/수정/삭제가 쓰기 TX로 덮어쓴다. create/update에서 실제 JPA 조회 후 파일 업로드 future.join을 기다리므로 연결이 계속 checkout된다.

PostFileCleanup.prepareUpload는 본 연결을 유지한 채 REQUIRES_NEW로 저널을 저장한다. suspend는 물리 연결 반환이 아니다. N개 본 TX가 풀 N개를 채운 뒤 추가 연결을 요구하면 Hikari timeout까지 진행이 막힌다. 이 현상은 PUT 지연이 없어도 생긴다.

완료 콜백도 본 연결 정리 이전에 process의 REQUIRES_NEW를 실행한다. process는 FOR UPDATE 행 잠금과 연결을 유지한 채 DELETE.join을 기다린다. 따라서 업로드뿐 아니라 느린 삭제/정리 워커도 같은 풀의 조회를 지연시킬 수 있다.

단순 풀 증가와 업로드 제한은 추가 슬롯/수용량을 조절할 뿐 개별 외부 I/O의 연결 점유를 없애지 않는다. 기존 행 잠금을 그냥 제거하면 살아 있는 업로드의 저널이 정리되거나, 정리 중인 파일이 뒤늦게 게시글에 채택될 수 있다.

## 검증 구분

- 기존 33/18/5는 구조에 결합된 단언을 유지한 **A 기준 구현** 회귀다. 테스트를 새 구조에 억지로 통과시킨 것으로 표현하지 않는다.
- 새 제품 C의 계약/장애/실제 PostgreSQL/JVM 복구는 TransactionRefactoringTest가 별도로 검증한다.
- 공통 S3 정확한 키 삭제, MVC 409, 일반 이미지 삭제 경계 테스트는 같은 현재 제품 코드의 공통 검증이기도 하다.
- 성능은 동일 외부 입력을 제공하는 별도 A/B/C 비교다. A 내부 메서드의 Barrier를 C에 강요하지 않는다.

기본 애플리케이션/프로젝트 compose는 기동하지 않았고, 운영 DB·AWS·운영 파일 저장소는 사용하지 않았다.
