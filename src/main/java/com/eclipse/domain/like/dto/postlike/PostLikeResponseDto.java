package com.eclipse.domain.like.dto.postlike;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.List;

@Getter
@AllArgsConstructor
public class PostLikeResponseDto {
    private Long boardId;
    private int likeCount;
    private List<PostLikeMemberDto> likedMembers;
}
