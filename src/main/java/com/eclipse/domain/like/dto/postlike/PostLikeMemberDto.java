package com.eclipse.domain.like.dto.postlike;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class PostLikeMemberDto {
    private Long memberId;
    private String nickname;
    private String profileImageUrl;
}
