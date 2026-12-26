# 공개 검증 자료

측정값을 재작성하지 않고 기존 실행 결과에서 선별한 자료다. 모든 성능 수치는 실제 PostgreSQL과 제어 가능한 로컬 객체 저장소 대역을 사용한 서비스·워커 호출 측정이다.

| 파일 | 내용 |
|---|---|
| [comparison.csv](comparison.csv) · [comparison.json](comparison.json) | 최종 A/B/C 조건별 집계, 연결 점유·성공률·정합성 결과 |
| [selected-summary.csv](selected-summary.csv) | 선택된 240개 실험 요약, 출처 실행 ID 포함 |
| [selected-requests.csv](selected-requests.csv) | 6,606회 서비스·워커 호출의 결과·지연, 출처 실행 ID 포함 |
| [test-results.json](test-results.json) | 성능 측정 종료 시점의 102개 최종 검증 집계와 알려진 한계 1개 |
| [environment.csv](environment.csv) | 최종 C 실행의 JDK·OS·CPU·Hikari 기록 |
| [measured-product-sha256.json](measured-product-sha256.json) | 측정 당시 게시글·S3·오류응답 Java 소스 해시, 공개 시점 일치 확인 |
| [prior-pool-comparison.csv](prior-pool-comparison.csv) | 이전 단계의 풀 고갈·진입 제한 실험 집계 |
| [publication-check.json](publication-check.json) | 개인 설정 없는 공개 스냅샷의 회귀·PostgreSQL·제품 검증 결과와 초기 재현성 문제 수정 |

A/B는 `run-2026-12-25T07-26-51.784751Z`, 최종 C는 `run-2026-12-25T07-46-48.451443Z`에서 선택했다. 중간 C 결과를 섞지 않았다. A/B와 최종 C의 실행 프로세스·컨테이너가 다르므로 실행 순서·JIT·장비 부하 차이를 완전히 제거하지 못한다.

`test-results.json`의 head는 당시 커밋 전 기준 SHA이며, `application_configuration_unchanged`와 보존 항목은 그 측정 단계의 기록이다. 이후 공개 준비에서 실제 설정·더미 초기화 자료를 추적에서 제외하고 환경변수 예제를 추가했으며 문서를 정리했다. 측정 대상 게시글·파일 처리 로직은 바꾸지 않았다. C 42개에는 재확인 기간 밖 늦은 PUT의 고아 발생을 확인하는 한계 재현 1개가 포함된다.

대용량 stdout·JUnit XML 사본·연결 샘플·중복 소스 스냅샷·리뷰 ZIP은 공개하지 않는다. 그러므로 선별 CSV만으로 연결 이벤트의 전체 집계를 독립 재구성할 수는 없다. [테스트와 실행 방법](../README.md)을 이용해 원시 자료를 다시 생성할 수 있고, `scripts/summarize_comparison.py`에는 원시 run 디렉터리 두 개를 입력해 집계하는 로직을 공개했다. 단일 A/B/C 재실행 결과를 사용하면 같은 run 디렉터리를 두 인자에 전달할 수 있다.

백분위는 nearest-rank 관측값이며 운영 SLA 추정치가 아니다. SQL 수는 PreparedStatement 실행만 포함하며 전체 SQL 수가 아니다. 자세한 한계는 [성능 분석](../transaction-refactoring/05-performance.md)을 참고한다.
