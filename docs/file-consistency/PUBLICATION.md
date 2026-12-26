# GitHub 공개 범위와 제외 파일

이번 정리는 `fix/post-file-transactions`에만 반영한다. 팀 프로젝트 종료 후 진행한 개인 개선이며 `main`·`dev` 수정·병합과 PR 생성은 수행하지 않는다.

## 외부 열람 조건

확인 시점의 `origin` 저장소 `2-Clips/Backend`는 **private**다. 인증된 계정으로 push·파일 검증은 가능하지만 비로그인 웹/API 요청은 404를 반환했다. 채용 담당자·실무진이 링크를 읽으려면 저장소 읽기 권한이 필요하다. 이번 작업에서는 팀 저장소의 공개 범위나 접근 권한을 변경하지 않았다.

## 포함

게시글 파일 보상·TX 분리 제품 코드, 001/002 검토용 SQL, 동결 기준 구현과 실제 PostgreSQL 회귀·복구·성능 테스트, 기술 문서, 약 1MB의 선별 측정 자료를 포함한다. 저장소 첫 README에서 기술 문서로 연결하고 기술 문서에서 실제 코드·테스트로 상대 링크를 제공한다.

## 제외

| 경로·패턴 | 처리와 이유 |
|---|---|
| `src/main/resources/application.yml` | Git 추적에서 제거하고 로컬 원본 유지. 실제 인증정보·환경 설정을 공개하지 않음 |
| `src/main/java/com/eclipse/global/config/DummyDataInitializer.java` | Git 추적에서 제거하고 로컬 원본 유지. 개인 식별 가능성이 있는 초기화 자료 제외 |
| `.env`, `.env.*` | 로컬 환경변수 파일 제외. `.env.example`은 비밀값 없는 예제에 한해 허용 |
| `docs/file-consistency/**/logs/` | 대용량 stdout·오류 스택·JUnit XML 중복 사본 제외 |
| `docs/file-consistency/**/metrics/` | 전체 원시 연결 샘플·중간 실행 제외. 공개 자료는 `evidence/`에 선별 |
| `docs/file-consistency/**/baseline/` | 중복 문서용 소스 사본 제외. 컴파일에 필요한 동결 기준은 `src/test/java/com/eclipse/baseline/`에 포함 |
| `docs/file-consistency/**/scripts/build_review_zip.py` | 로컬 절대 경로를 사용하는 일회성 패키징 도구 제외 |
| `docs/file-consistency/**/*.zip`, `**/*.diff` | 로컬 리뷰 묶음과 중복 diff 제외 |
| `.DS_Store`, `**/__pycache__/`, `.gradle/`, `build/`, IDE 파일 | OS·캐시·빌드·임시 산출물 제외 |

Docker Compose의 고정 비밀번호와 개인 네트워크 CORS 값·프로필 객체 경로의 환경 의존값은 환경변수/외부 설정으로 교체했다. `application.example.yml`은 환경변수 자리표시자만 담는다. 테스트의 합성 데이터와 Testcontainers 임시 인증값은 실제 운영 인증정보가 아니다.

이 제외는 **현재 브랜치의 파일 트리와 새로 추가하는 자료**에 대한 조치다. 이미 저장소 과거 커밋에 들어 있던 인증정보·개인 자료를 Git 이력에서 지우지는 않는다. 인증정보 폐기·재발급과 과거 이력 정리는 별도 조치이며, 이 작업에서는 팀 브랜치 변경이나 force push를 하지 않는다.
