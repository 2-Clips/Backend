package com.eclipse.domain.like.dto.postlike;


import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class PostLikeToggleResponseDto {
    private Long memberId;
    private Long postId;
    private boolean liked;
    private int likeCount;
}
