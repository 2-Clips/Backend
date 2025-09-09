package com.eclipse.domain.post.repository;

import com.eclipse.domain.post.entity.PostDocument;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.SearchHit;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.data.elasticsearch.core.query.StringQuery;
import org.springframework.stereotype.Component;
import java.util.List;
import java.util.stream.Collectors;

@Slf4j
@Component
class AdvancedSearchUtils {

    private final ElasticsearchOperations elasticsearchOperations;

    public AdvancedSearchUtils(ElasticsearchOperations elasticsearchOperations) {
        this.elasticsearchOperations = elasticsearchOperations;
    }

    // Function Score를 사용한 인기도 계산
    public Page<PostDocument> searchWithPopularityScore(String keyword, Pageable pageable) {
        String query = """
            {
                "query": {
                    "function_score": {
                        "query": {
                            "bool": {
                                "must": [
                                    {
                                        "multi_match": {
                                            "query": "%s",
                                            "fields": ["caption^3", "hashtags^2", "authorNickname"],
                                            "type": "best_fields",
                                            "fuzziness": "AUTO"
                                        }
                                    }
                                ],
                                "filter": [
                                    {"term": {"deleted": false}},
                                    {"term": {"visibility": "PUBLIC"}}
                                ]
                            }
                        },
                        "functions": [
                            {
                                "field_value_factor": {
                                    "field": "likeCount",
                                    "factor": 1.5,
                                    "modifier": "log1p"
                                }
                            },
                            {
                                "field_value_factor": {
                                    "field": "viewCount",
                                    "factor": 0.5,
                                    "modifier": "log1p"
                                }
                            },
                            {
                                "field_value_factor": {
                                    "field": "commentCount",
                                    "factor": 1.0,
                                    "modifier": "log1p"
                                }
                            }
                        ],
                        "score_mode": "sum",
                        "boost_mode": "multiply"
                    }
                }
            }
            """.formatted(keyword);

        StringQuery searchQuery = new StringQuery(query);
        searchQuery.setPageable(pageable);

        SearchHits<PostDocument> searchHits = elasticsearchOperations.search(searchQuery, PostDocument.class);
        List<PostDocument> content = searchHits.stream()
                .map(SearchHit::getContent)
                .collect(Collectors.toList());

        return new PageImpl<>(content, pageable, searchHits.getTotalHits());
    }

    // More Like This 쿼리 (콘텐츠 기반 유사도)
    public List<PostDocument> findSimilarPostsMLT(Long postId, int size) {
        String query = """
            {
                "query": {
                    "bool": {
                        "must": [
                            {
                                "more_like_this": {
                                    "fields": ["caption", "hashtags"],
                                    "like": [
                                        {
                                            "_index": "posts",
                                            "_id": "%d"
                                        }
                                    ],
                                    "min_term_freq": 1,
                                    "min_doc_freq": 1,
                                    "max_query_terms": 25
                                }
                            }
                        ],
                        "filter": [
                            {"term": {"deleted": false}},
                            {"term": {"visibility": "PUBLIC"}}
                        ],
                        "must_not": [
                            {"term": {"postId": %d}}
                        ]
                    }
                },
                "size": %d
            }
            """.formatted(postId, postId, size);

        StringQuery searchQuery = new StringQuery(query);

        SearchHits<PostDocument> searchHits = elasticsearchOperations.search(searchQuery, PostDocument.class);
        return searchHits.stream()
                .map(SearchHit::getContent)
                .collect(Collectors.toList());
    }
}