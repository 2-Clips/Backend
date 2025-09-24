package com.eclipse.domain.post.repository.elasticsearch;

import com.eclipse.domain.post.entity.PostDocument;
import com.eclipse.domain.post.entity.VisibilityType;
import org.springframework.data.domain.Page;
import org.springframework.data.elasticsearch.annotations.Query;
import org.springframework.data.elasticsearch.repository.ElasticsearchRepository;

import org.springframework.data.domain.Pageable;
import java.util.List;
import java.util.Optional;

public interface PostElasticSearchRepository extends ElasticsearchRepository<PostDocument, String> {

    //특정 해시태그를 포함하는 게시물 검색
    List<PostDocument> findByHashtagsContaining(String hashtag);

    //팔로우 중인 작성자들의 공개 범위의 삭제되지 않은 게시물들 조회
    Page<PostDocument> findByAuthorNicknameInAndVisibilityAndDeletedFalseOrderByCreatedAtDesc(
            List<String> authorNicknames,
            VisibilityType visibility,
            Pageable pageable);

    //전체 페이징 조회
    Page<PostDocument> findAllByOrderByCreatedAtDesc(Pageable pageable);


    //특정 작성자의 게시물들 검색 (본인의 게시물들 조회할 때 사용)
    Page<PostDocument> findByAuthorNicknameAndDeletedFalse(String nickname, Pageable pageable);

    //특정 작성자의 공개 범위의 삭제되지 않은 게시물들 검색
    Page<PostDocument> findByAuthorNicknameAndVisibilityAndDeletedFalse(String nickname, VisibilityType visibility,
                                                                        Pageable pageable);

    //특정 공개 범위의 삭제되지 않은 게시물들 검색
    List<PostDocument> findByVisibilityAndDeletedFalse(VisibilityType visibility);

    //삭제되지 않은 공개 게시물 페이징 조회
    List<PostDocument> findByVisibilityAndDeletedFalse(VisibilityType visibility, Pageable pageable);

    //키워드로 캡션 검색
    @Query("{\"match\": {\"caption\": {\"query\": \"?0\", \"fuzziness\": \"AUTO\"}}}")
    Page<PostDocument> searchByCaption(String keyword, Pageable pageable);

    //해시태그 리스트로 검색
    @Query("{\"terms\": {\"hashtags\": ?0}}")
    List<PostDocument> findByHashtagsIn(List<String> hashtags);

    //멘션 리스트로 검색
    @Query("{\"terms\": {\"mentions\": ?0}}")
    List<PostDocument> findByMentionsIn(List<String> mentions);

    //좋아요 수가 특정 값 이상인 게시물
    Page<PostDocument> findByLikeCountGreaterThanEqualAndDeletedFalse(Integer likeCount, Pageable pageable);

    //조회수가 특정 값 이상인 게시물
    Page<PostDocument> findByViewCountGreaterThanEqualAndDeletedFalse(Integer viewCount, Pageable pageable);

    Optional<PostDocument> findByPostIdAndDeletedFalse(Long postId);

    //게시물 ID로 조회
    PostDocument findByPostId(Long postId);

    //게시물 ID 존재 여부 확인
    boolean existsByPostId(Long postId);


}
