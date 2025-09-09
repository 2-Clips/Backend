package com.eclipse.domain.post.repository.elasticsearch;

import com.eclipse.domain.post.dto.PostSearchCriteria;
import com.eclipse.domain.post.entity.PostDocument;
import com.eclipse.domain.post.entity.VisibilityType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Map;

public interface PostSearchRepositoryCustom {

    //통합 검색 (캡션, 해시태그, 작성자)
    Page<PostDocument> searchPosts(String keyword, Pageable pageable);

    //고급 검색 (다중 필터)
    Page<PostDocument> advancedSearch(String keyword,
                                      List<String> hashtags,
                                      String authorNickname,
                                      Long authorId,
                                      Integer minLikes,
                                      Integer minViews,
                                      VisibilityType visibility,
                                      Pageable pageable);

    //인기 게시물로 검색
    Page<PostDocument> searchPopularPosts(Integer minLikes,
                                          Integer minComments,
                                          Integer minViews,
                                          Pageable pageable);

    //해시태그 자동완성
    List<String> suggestHashtags(String prefix, int size);

    //Search As You Type
    List<PostDocument> searchAsYouType(String query, int size);

    //트랜딩 해시태그
    List<Map.Entry<String, Long>> getTrendingHashtags(int size);

    //유사 게시물 검색(More Like This)
    List<PostDocument> findSimilarPosts(Long postId, int size);

    //복합 조건 검색
    Page<PostDocument> searchWithFilters(PostSearchCriteria criteria, Pageable pageable);

//    Page<PostDocument> findHomeFeedPosts(Long userId, Pageable pageable);

}
