package com.eclipse.domain.post.repository.elasticsearch;

import com.eclipse.domain.post.dto.PostSearchCriteria;
import com.eclipse.domain.post.entity.PostDocument;
import com.eclipse.domain.post.entity.VisibilityType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.SearchHit;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.data.elasticsearch.core.query.Criteria;
import org.springframework.data.elasticsearch.core.query.CriteriaQuery;
import org.springframework.data.elasticsearch.core.query.StringQuery;
import org.springframework.stereotype.Repository;

import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Slf4j
@Repository
@RequiredArgsConstructor
public class PostSearchRepositoryImpl implements PostSearchRepositoryCustom {

    private final ElasticsearchOperations elasticsearchOperations;
    private final PostElasticSearchRepository postElasticSearchRepository; // 기본 repository 주입

    @Override
    public Page<PostDocument> searchPosts(String keyword, Pageable pageable) {
        if (keyword == null || keyword.trim().isEmpty()) {
            return Page.empty(pageable);
        }

        // Criteria API 사용 - 가장 안정적
        Criteria criteria = new Criteria("deleted").is(false)
                .and("visibility").is(VisibilityType.PUBLIC.name())
                .and(
                        new Criteria("caption").matches(keyword)
                                .or("hashtags").matches(keyword)
                                .or("authorNickname").matches(keyword)
                );

        CriteriaQuery searchQuery = new CriteriaQuery(criteria);
        searchQuery.setPageable(pageable);

        SearchHits<PostDocument> searchHits = elasticsearchOperations.search(searchQuery, PostDocument.class);
        return convertToPage(searchHits, pageable);
    }

    @Override
    public Page<PostDocument> advancedSearch(
            String keyword,
            List<String> hashtags,
            String authorNickname,
            Long authorId,
            Integer minLikes,
            Integer minViews,
            VisibilityType visibility,
            Pageable pageable) {

        // 기본 criteria
        Criteria criteria = new Criteria("deleted").is(false);

        // visibility 필터
        if (visibility != null) {
            criteria = criteria.and("visibility").is(visibility.name());
        } else {
            criteria = criteria.and("visibility").is(VisibilityType.PUBLIC.name());
        }

        // 키워드 검색
        if (keyword != null && !keyword.trim().isEmpty()) {
            Criteria keywordCriteria = new Criteria("caption").matches(keyword)
                    .or("hashtags").matches(keyword)
                    .or("authorNickname").matches(keyword);
            criteria = criteria.and(keywordCriteria);
        }

        // 해시태그 필터
        if (hashtags != null && !hashtags.isEmpty()) {
            Criteria hashtagCriteria = new Criteria("hashtags").in(hashtags);
            criteria = criteria.and(hashtagCriteria);
        }

        // 작성자 필터
        if (authorNickname != null && !authorNickname.trim().isEmpty()) {
            criteria = criteria.and("authorNickname").is(authorNickname);
        }

        if (authorId != null) {
            criteria = criteria.and("authorId").is(authorId);
        }

        // Range 필터
        if (minLikes != null) {
            criteria = criteria.and("likeCount").greaterThanEqual(minLikes);
        }

        if (minViews != null) {
            criteria = criteria.and("viewCount").greaterThanEqual(minViews);
        }

        CriteriaQuery searchQuery = new CriteriaQuery(criteria);
        searchQuery.setPageable(pageable);

        SearchHits<PostDocument> searchHits = elasticsearchOperations.search(searchQuery, PostDocument.class);
        return convertToPage(searchHits, pageable);
    }

    @Override
    public Page<PostDocument> searchPopularPosts(
            Integer minLikes,
            Integer minComments,
            Integer minViews,
            Pageable pageable) {

        // Criteria로 필터링 - 가장 안정적인 방법
        Criteria criteria = new Criteria("deleted").is(false)
                .and("visibility").is(VisibilityType.PUBLIC.name());

        if (minLikes != null) {
            criteria = criteria.and("likeCount").greaterThanEqual(minLikes);
        }
        if (minComments != null) {
            criteria = criteria.and("commentCount").greaterThanEqual(minComments);
        }
        if (minViews != null) {
            criteria = criteria.and("viewCount").greaterThanEqual(minViews);
        }

        CriteriaQuery searchQuery = new CriteriaQuery(criteria);

        // 정렬 추가 - 인기도 순
        searchQuery.addSort(Sort.by(Sort.Direction.DESC, "likeCount"));
        searchQuery.addSort(Sort.by(Sort.Direction.DESC, "viewCount"));
        searchQuery.addSort(Sort.by(Sort.Direction.DESC, "commentCount"));
        searchQuery.setPageable(pageable);

        SearchHits<PostDocument> searchHits = elasticsearchOperations.search(searchQuery, PostDocument.class);
        return convertToPage(searchHits, pageable);
    }

    @Override
    public List<String> suggestHashtags(String prefix, int size) {
        if (prefix == null || prefix.trim().isEmpty()) {
            return new ArrayList<>();
        }

        // prefix 검색을 위한 Criteria
        Criteria criteria = new Criteria("deleted").is(false)
                .and("visibility").is(VisibilityType.PUBLIC.name())
                .and("hashtagCompletions").startsWith(prefix.toLowerCase());

        CriteriaQuery searchQuery = new CriteriaQuery(criteria);
        searchQuery.setMaxResults(size * 3);
        searchQuery.addFields("hashtags"); // 특정 필드만 가져오기

        SearchHits<PostDocument> searchHits = elasticsearchOperations.search(searchQuery, PostDocument.class);

        // 중복 제거하고 prefix로 시작하는 것만 필터링
        return searchHits.stream()
                .flatMap(hit -> {
                    PostDocument doc = hit.getContent();
                    return doc.getHashtags() != null ? doc.getHashtags().stream() : Stream.empty();
                })
                .filter(tag -> tag.toLowerCase().startsWith(prefix.toLowerCase()))
                .distinct()
                .limit(size)
                .collect(Collectors.toList());
    }

    @Override
    public List<PostDocument> searchAsYouType(String query, int size) {
        if (query == null || query.trim().isEmpty()) {
            return new ArrayList<>();
        }

        // Search as you type을 위한 Criteria
        Criteria criteria = new Criteria("deleted").is(false)
                .and("visibility").is(VisibilityType.PUBLIC.name())
                .and(
                        new Criteria("caption").contains(query)
                                .or("hashtagSuggest").contains(query)
                                .or("authorNickname").startsWith(query)
                );

        CriteriaQuery searchQuery = new CriteriaQuery(criteria);
        searchQuery.setMaxResults(size);

        SearchHits<PostDocument> searchHits = elasticsearchOperations.search(searchQuery, PostDocument.class);
        return searchHits.stream()
                .map(SearchHit::getContent)
                .collect(Collectors.toList());
    }

    @Override
    public List<Map.Entry<String, Long>> getTrendingHashtags(int size) {
        // StringQuery로 Aggregation 실행
        String aggregationQuery = """
            {
                "size": 0,
                "query": {
                    "bool": {
                        "filter": [
                            {"term": {"deleted": false}},
                            {"term": {"visibility": "%s"}},
                            {
                                "range": {
                                    "createdAt": {
                                        "gte": "now-7d/d"
                                    }
                                }
                            }
                        ]
                    }
                },
                "aggs": {
                    "trending_hashtags": {
                        "terms": {
                            "field": "hashtags.keyword",
                            "size": %d,
                            "order": {
                                "_count": "desc"
                            }
                        }
                    }
                }
            }
            """.formatted(VisibilityType.PUBLIC.name(), size);

        StringQuery searchQuery = new StringQuery(aggregationQuery);
        SearchHits<PostDocument> searchHits = elasticsearchOperations.search(searchQuery, PostDocument.class);

        // Aggregation 결과 처리
        List<Map.Entry<String, Long>> trendingHashtags = new ArrayList<>();

        if (searchHits.hasAggregations()) {
            // Elasticsearch Aggregation 결과 파싱
            // 실제 구현은 사용하는 Elasticsearch 클라이언트 버전에 따라 다를 수 있음
            try {
                // Aggregations를 Map으로 변환하여 처리
                var aggregations = searchHits.getAggregations();
                if (aggregations != null) {
                    log.info("Processing trending hashtags aggregations");
                    // 여기에 실제 aggregation 파싱 로직 추가
                    // 예: aggregations.get("trending_hashtags") 처리
                }
            } catch (Exception e) {
                log.error("Error processing trending hashtags aggregations", e);
            }
        }

        return trendingHashtags;
    }

    @Override
    public List<PostDocument> findSimilarPosts(Long postId, int size) {
        // PostDocumentRepository를 사용하여 postId로 조회
        Optional<PostDocument> optionalPost = postElasticSearchRepository.findByPostIdAndDeletedFalse(postId);

        if (optionalPost.isEmpty()) {
            return new ArrayList<>();
        }

        PostDocument sourcePost = optionalPost.get();

        // 해시태그 기반 유사 게시물 검색
        if (sourcePost.getHashtags() != null && !sourcePost.getHashtags().isEmpty()) {
            Criteria criteria = new Criteria("deleted").is(false)
                    .and("visibility").is(VisibilityType.PUBLIC.name())
                    .and("postId").notIn(postId) // postId가 같지 않은 것 (자기 자신 제외)
                    .and("hashtags").in(new ArrayList<>(sourcePost.getHashtags()));

            CriteriaQuery searchQuery = new CriteriaQuery(criteria);
            searchQuery.setMaxResults(size);

            // 유사도 순으로 정렬 (공통 해시태그가 많은 순)
            searchQuery.addSort(Sort.by(Sort.Direction.DESC, "_score"));

            SearchHits<PostDocument> searchHits = elasticsearchOperations.search(searchQuery, PostDocument.class);
            return searchHits.stream()
                    .map(SearchHit::getContent)
                    .collect(Collectors.toList());
        }

        // 해시태그가 없는 경우 같은 작성자의 다른 게시물 반환
        if (sourcePost.getAuthorId() != null) {
            Criteria criteria = new Criteria("deleted").is(false)
                    .and("visibility").is(VisibilityType.PUBLIC.name())
                    .and("postId").notIn(postId)
                    .and("authorId").is(sourcePost.getAuthorId());

            CriteriaQuery searchQuery = new CriteriaQuery(criteria);
            searchQuery.setMaxResults(size);
            searchQuery.addSort(Sort.by(Sort.Direction.DESC, "createdAt"));

            SearchHits<PostDocument> searchHits = elasticsearchOperations.search(searchQuery, PostDocument.class);
            return searchHits.stream()
                    .map(SearchHit::getContent)
                    .collect(Collectors.toList());
        }

        return new ArrayList<>();
    }

    @Override
    public Page<PostDocument> searchWithFilters(PostSearchCriteria criteria, Pageable pageable) {
        if (criteria == null) {
            return Page.empty(pageable);
        }

        // 기본 필터 - 삭제되지 않은 게시물
        Criteria searchCriteria = new Criteria("deleted").is(false);

        // Visibility 필터
        if (criteria.getVisibility() != null) {
            searchCriteria = searchCriteria.and("visibility").is(criteria.getVisibility().name());
        } else if (criteria.getDeleted() == null || !criteria.getDeleted()) {
            // 기본적으로 공개 게시물만 검색
            searchCriteria = searchCriteria.and("visibility").is(VisibilityType.PUBLIC.name());
        }

        // 키워드 검색
        if (criteria.getKeyword() != null && !criteria.getKeyword().trim().isEmpty()) {
            Criteria keywordCriteria = new Criteria("caption").matches(criteria.getKeyword())
                    .or("hashtags").matches(criteria.getKeyword())
                    .or("authorNickname").matches(criteria.getKeyword());
            searchCriteria = searchCriteria.and(keywordCriteria);
        }

        // 해시태그 필터
        if (criteria.getHashtags() != null && !criteria.getHashtags().isEmpty()) {
            searchCriteria = searchCriteria.and("hashtags").in(criteria.getHashtags());
        }

        // 작성자 필터
        if (criteria.getAuthorNickname() != null && !criteria.getAuthorNickname().trim().isEmpty()) {
            searchCriteria = searchCriteria.and("authorNickname").is(criteria.getAuthorNickname());
        }

        if (criteria.getAuthorId() != null) {
            searchCriteria = searchCriteria.and("authorId").is(criteria.getAuthorId());
        }

        // 좋아요 수 범위 필터
        if (criteria.getMinLikes() != null) {
            searchCriteria = searchCriteria.and("likeCount").greaterThanEqual(criteria.getMinLikes());
        }

        // 조회수 범위 필터
        if (criteria.getMinViews() != null) {
            searchCriteria = searchCriteria.and("viewCount").greaterThanEqual(criteria.getMinViews());
        }

        // 댓글 수 범위 필터
        if (criteria.getMinComments() != null) {
            searchCriteria = searchCriteria.and("commentCount").greaterThanEqual(criteria.getMinComments());
        }

        // 날짜 범위 필터
        if (criteria.getStartDate() != null && criteria.getEndDate() != null) {
            searchCriteria = searchCriteria.and("createdAt").between(criteria.getStartDate(), criteria.getEndDate());
        } else if (criteria.getStartDate() != null) {
            searchCriteria = searchCriteria.and("createdAt").greaterThanEqual(criteria.getStartDate());
        } else if (criteria.getEndDate() != null) {
            searchCriteria = searchCriteria.and("createdAt").lessThanEqual(criteria.getEndDate());
        }

        CriteriaQuery searchQuery = new CriteriaQuery(searchCriteria);

        // 정렬 설정
        if (criteria.getSortBy() != null) {
            switch (criteria.getSortBy()) {
                case LATEST:
                    searchQuery.addSort(Sort.by(Sort.Direction.DESC, "createdAt"));
                    break;
                case POPULAR:
                    searchQuery.addSort(Sort.by(Sort.Direction.DESC, "likeCount"));
                    searchQuery.addSort(Sort.by(Sort.Direction.DESC, "viewCount"));
                    break;
                case MOST_LIKED:
                    searchQuery.addSort(Sort.by(Sort.Direction.DESC, "likeCount"));
                    break;
                case MOST_VIEWED:
                    searchQuery.addSort(Sort.by(Sort.Direction.DESC, "viewCount"));
                    break;
                case MOST_COMMENTED:
                    searchQuery.addSort(Sort.by(Sort.Direction.DESC, "commentCount"));
                    break;
                case RELEVANCE:
                default:
                    // 기본 정렬 (relevance score)
                    searchQuery.addSort(Sort.by(Sort.Direction.DESC, "_score"));
                    break;
            }
        }

        searchQuery.setPageable(pageable);

        SearchHits<PostDocument> searchHits = elasticsearchOperations.search(searchQuery, PostDocument.class);
        return convertToPage(searchHits, pageable);
    }

    // TODO: 팔로우 구현 후 홈 피드 게시물 조회 로직 추가
//    @Override
//    public Page<PostDocument> findHomeFeedPosts(Long userId, Pageable pageable) {
//        // 팔로우한 사용자의 게시물과 본인의 게시물 조회
//
//    }

    // Helper method
    private Page<PostDocument> convertToPage(SearchHits<PostDocument> searchHits, Pageable pageable) {
        List<PostDocument> content = searchHits.stream()
                .map(SearchHit::getContent)
                .collect(Collectors.toList());

        return new PageImpl<>(content, pageable, searchHits.getTotalHits());
    }
}