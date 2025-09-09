package com.eclipse.domain.post.dto;

import com.eclipse.domain.post.entity.VisibilityType;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.List;

@Getter
@Setter
@Builder
public class PostSearchCriteria {
    private String keyword;
    private List<String> hashtags;
    private String authorNickname;
    private Long authorId;
    private Integer minLikes;
    private Integer minViews;
    private Integer minComments;
    private VisibilityType visibility;
    private LocalDateTime startDate;
    private LocalDateTime endDate;
    private Boolean deleted;
    private SortType sortBy;

    public enum SortType {
        RELEVANCE,
        LATEST,
        POPULAR,
        MOST_LIKED,
        MOST_VIEWED,
        MOST_COMMENTED
    }
}
