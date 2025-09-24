package com.eclipse.domain.follow.dto;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class UnfollowResponseDto {
    private Long followerId;
    private Long followingId;
    private String followerNickName;
    private String followingNickName;
    private String followerProfileImageUrl;
    private String followingProfileImageUrl;
    private int followerCount;
    private int followingCount;
    private boolean followedStatus;
}
