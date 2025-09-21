package com.eclipse.domain.like.dto.commentlike;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@AllArgsConstructor
public class CommentLikeToggleResponseDto {
    private Long memberId;
    private Long commentId;
    private boolean liked;
    private int likeCount;
}
