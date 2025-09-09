package com.eclipse.domain.like.service;

import com.eclipse.domain.like.dto.postlike.PostLikeResponseDto;
import com.eclipse.domain.like.dto.postlike.PostLikeToggleResponseDto;

public interface PostLikeService {
    PostLikeToggleResponseDto togglePostLike(Long userId, Long memberId);
    PostLikeResponseDto getPostLikesByBoard(Long boardId);
}
