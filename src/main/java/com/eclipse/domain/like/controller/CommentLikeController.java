package com.eclipse.domain.like.controller;

import com.eclipse.domain.like.dto.commentlike.CommentLikeToggleResponseDto;
import com.eclipse.domain.like.service.CommentLikeService;
import com.eclipse.global.response.ApiResponse;
import com.eclipse.global.response.SuccessCode;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/comments")
@RequiredArgsConstructor
public class CommentLikeController {

    private final CommentLikeService commentLikeService;

    //좋아요 등록 및 삭제
    @PostMapping("/{commentId}/likes")
    public ResponseEntity<ApiResponse<CommentLikeToggleResponseDto>> toggleLike(
            @AuthenticationPrincipal Long memberId,
            @PathVariable Long commentId) {
        CommentLikeToggleResponseDto responseDto = commentLikeService.toggleCommentLike(commentId, memberId);
        return ApiResponse.toResponseEntity(SuccessCode.OK, responseDto);
    }
}
