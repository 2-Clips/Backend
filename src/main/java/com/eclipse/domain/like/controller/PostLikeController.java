package com.eclipse.domain.like.controller;

import com.eclipse.domain.like.dto.postlike.PostLikeResponseDto;
import com.eclipse.domain.like.dto.postlike.PostLikeToggleResponseDto;
import com.eclipse.domain.like.service.PostLikeService;
import com.eclipse.global.response.ApiResponse;
import com.eclipse.global.response.SuccessCode;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/posts")
@RequiredArgsConstructor
public class PostLikeController {

    private final PostLikeService postLikeService;

    // 좋아요 등록 및 삭제
    @PostMapping("/{postId}/likes")
    public ResponseEntity<ApiResponse<PostLikeToggleResponseDto>> toggleLike(
            @AuthenticationPrincipal Long memberId,
            @PathVariable Long postId) {
        PostLikeToggleResponseDto response = postLikeService.togglePostLike(memberId, postId);
        return ApiResponse.toResponseEntity(SuccessCode.CREATED, response);
    }

    // 특정 게시글의 좋아요 누른 회원 목록 조회
    @GetMapping("/{postId}/likes/members")
    public ResponseEntity<ApiResponse<PostLikeResponseDto>> getLikeMembers(@PathVariable Long postId) {
        PostLikeResponseDto response = postLikeService.getPostLikesByBoard(postId);
        return ApiResponse.toResponseEntity(SuccessCode.OK, response);
    }
}
