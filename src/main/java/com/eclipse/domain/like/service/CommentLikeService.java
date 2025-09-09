package com.eclipse.domain.like.service;

import com.eclipse.domain.like.dto.commentlike.CommentLikeToggleResponseDto;

public interface CommentLikeService {
    CommentLikeToggleResponseDto toggleCommentLike(Long commentId, Long memberId);
}
