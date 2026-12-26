> 초기 개선·검증 단계의 기록입니다. 현재 제품 구현·최종 측정은 [종합 README](README.md)를 참고하세요.

# 기존 구조와 확인한 문제

## 작업 기준

저장소 루트는 상위 eclipse 디렉터리가 아닌 `Backend`다. 시작 브랜치 `main`(b46992a), 작업 전 변경 사항 없음. 로컬 원격 추적 참조 `origin/dev`(a771689)는 main 대비 32개 파일 변경, 1,031줄 추가/49줄 삭제였으며 게시글 홈 피드와 최신 영상 업로드 변경을 포함했다. 이를 기준으로 `fix/post-file-consistency`를 생성했다. 원격 fetch/push, 운영 접속은 수행하지 않았다. 따라서 원격 서버의 현재 최신 상태를 확인했다고 주장하지 않는다.

## 호출 경로와 트랜잭션

- `PostController.createPost/updatePost/deletePost` → `PostServiceImpl`의 동기 서비스 메서드.
- `PostServiceImpl` 클래스 기본값은 `@Transactional(readOnly=true)`, 등록·수정·삭제에는 쓰기 트랜잭션이 있다.
- `createPost` → `uploadFilesToS3` → `S3AsyncService.uploadFile` → 업로드 future `.join()` → `PostRepository.save` → `PostElasticSearchRepository.save` → DTO 반환 → Spring 프록시가 실제 DB 커밋.
- 기존 `uploadFilesToS3`는 여러 future를 만들고 `allOf.thenApply`에서 URL을 수집했다. 일부 future가 실패하면 성공한 URL 목록을 호출자에게 전달하거나 보상하지 않았다.
- `updatePost`는 `post_images/{postId}/` 목록을 조회하고 삭제 future를 join한 후 `post_images/{s3Id}/{시각}_{원본파일명}`에 업로드했다. 첨부 파일이 없으면 mediaItems를 비웠다.
- `deletePost`는 DB 및 검색 문서만 삭제하고 파일을 삭제하지 않았다.
- 파일 메타데이터는 `Post.s3Id`와 JSONB `mediaItems` URL 목록이다. 별도 파일 엔티티나 객체 키 소유권 테이블은 없었다.
- 외부 파일 저장소와 검색 저장소는 DB 트랜잭션에 참여하지 않는다. RuntimeException은 기본 롤백 대상이지만 외부 PUT/DELETE는 되돌아가지 않는다. `save()`와 커밋은 서로 다른 시점이다.

## 코드에 근거한 가설 판단

| 가설 | 확인한 코드·판정 |
|---|---|
| 업로드 후 DB 실패 시 잔존 | createPost 및 updatePost에 보상 처리 없음. 테스트로 확인 |
| 기존 파일 선삭제 후 업로드 실패로 유실 | 선삭제 순서는 존재. 그러나 UUID 업로드 폴더와 숫자 삭제 폴더가 달라 일반 등록 데이터에서는 기존 파일이 유지됐다. 유실을 실제 발생한 결과로 기록하지 않음 |
| s3Id/postId 불일치 | updatePost의 folderPath와 uploadFilesToS3의 fileName에서 확인. 정상 교체 후 기존 파일 잔존 재현 |
| 부분 업로드 정리 누락 | allOf 실패 시 성공 목록을 얻지 못하고 보상 없음. 재현 |
| DB 성공 후 파일 삭제 실패 | 기존 수정은 실제 기존 키를 대상으로 하지 않아 이 순서 자체가 없음. 기존 코드의 삭제 실패 주입과 경로 불일치를 구분해야 함 |
| 비동기 DB 작업의 TX 참여 | 게시글은 join 후 요청 스레드에서 save하므로 비동기 콜백 DB 저장 문제는 아님. 영상은 아래 별도 위험 존재 |
| 동시 수정 및 재시도 | 기존 Post에는 @Version이나 수정 잠금이 없었다. 기존 키 재사용 위험은 시각+원본이름 생성 규칙에 존재하지만 충돌 빈도는 측정하지 않음 |

기존 원본은 `git show a771689:src/main/java/com/eclipse/domain/post/service/PostServiceImpl.java`와 테스트의 `LegacyPostServiceImpl`로 확인한다. 테스트 스냅샷은 서비스 등록 애너테이션 제거, 클래스 이름 변경, Lombok 생성자/로거 수동 전개 외에 기존 처리 흐름을 보존했다.

## 원본 코드 위치

기준 커밋 a771689의 `src/main/java/com/eclipse/domain/post/service/PostServiceImpl.java`에서 createPost는 57행, 업로드 대기는 64행, DB save는 80행이다. updatePost는 89행, 잘못된 삭제 prefix는 98행, 신규 업로드는 118행이다. deletePost는 145행이며 업로드 helper는 253행, allOf 수집은 269행이다. 현재 수정된 파일의 행 번호와 혼동하지 않는다.

`VideoService.uploadVideo`는 42행, 비동기 저장 콜백은 53행, deleteVideo는 63행이다. `QnaService.updateQna`의 선삭제 prefix는 83행, 신규 업로드는 103행이다.

## 공유 저장소와 다른 기능

`S3AsyncService.deleteFiles`는 기존에 HTTP 200의 객체별 errors를 확인하지 않았다. 이번 게시글 정리에서도 사용하므로 수정 범위에 포함했다. `deleteFile`은 버전 목록을 prefix로 조회하고 예외를 삼키며, `extractFileName`은 마지막 경로 조각만 반환한다. 게시글 개선에서는 이 두 메서드를 사용하지 않는다.

`VideoService.uploadVideo`는 `@Transactional` 메서드에서 future를 반환하고 `thenApply` 안에서 `videoRepository.save`한다. 콜백이 나중에 SDK 스레드에서 실행되면 요청 스레드 트랜잭션에 참여하지 않는다. 이미 완료된 future라면 현재 스레드에서 실행될 수도 있어 항상 별도 스레드라고 단정할 수 없다. 저장소 메서드 자체의 트랜잭션과 멤버/과목 지연 로딩도 구분해야 한다. 영상 삭제도 파일 정리를 하지 않는다.

`QnaService`와 프로필 이미지 교체에도 선삭제·보상 누락 계열의 코드가 있다. 게시글 이미지 검증에 집중하고 영상·Q&A·프로필 복구 프로토콜은 구현하지 않았다. 이들에 대한 완전한 해결을 주장하지 않는다.

일반 `ImageAsyncController.deleteImage`도 분석 중 확인했다. 기존에는 인증된 사용자가 임의 fileName을 넘겨 prefix 기반 deleteFile을 호출할 수 있었으므로, 게시글 정리 프로토콜의 우회 경로였다. 동일 파일 삭제 문제로 범위를 제한적으로 확장해 관리 경로/빈 키는 403으로 거부하고 루트 파일만 정확한 키로 삭제하도록 바꿨다. 일반 루트 파일 자체의 사용자별 소유권 메타데이터는 기존에 없어 이번에도 별도 보안 설계 과제로 남는다.
