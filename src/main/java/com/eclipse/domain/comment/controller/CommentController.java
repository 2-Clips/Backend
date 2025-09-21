package com.eclipse.domain.comment.controller;

import com.eclipse.domain.comment.dto.*;
import com.eclipse.domain.comment.service.CommentService;
import com.eclipse.global.response.ApiResponse;
import com.eclipse.global.response.SuccessCode;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/comments")
@RequiredArgsConstructor
public class CommentController {

    private final CommentService commentService;

    //댓글 작성
    @PostMapping("/post/{postId}")
    public ResponseEntity<ApiResponse<CommentResponseDto>> createComment(
            @AuthenticationPrincipal Long memberId,
            @PathVariable Long postId,
            @RequestBody @Valid CommentCreateDto commentRequest) {
        commentRequest.setPostId(postId); // 댓글이 속한 게시물 ID 설정
        CommentResponseDto newComment = commentService.createPostComments(memberId, commentRequest);
        return ApiResponse.toResponseEntity(SuccessCode.CREATED, newComment);
    }

    //질문에 대한 댓글 작성
    @PostMapping("/qna/{qnaId}")
    public ResponseEntity<ApiResponse<CommentResponseDto>> createCommentToQna(
            @AuthenticationPrincipal Long memberId,
            @PathVariable Long qnaId,
            @RequestBody @Valid CommentCreateDto commentRequest) {
        commentRequest.setQnaId(qnaId); // 댓글이 속한 QnA ID 설정
        CommentResponseDto newComment = commentService.createQnaComments(memberId, commentRequest);
        return ApiResponse.toResponseEntity(SuccessCode.CREATED, newComment);
    }

    //댓글 수정
    @PutMapping("/{commentId}/update")
    public ResponseEntity<ApiResponse<CommentResponseDto>> update(
            @AuthenticationPrincipal Long memberId,
            @PathVariable Long commentId,
            @RequestBody @Valid CommentUpdateDto commentRequest) {
        CommentResponseDto updatedComment = commentService.update(memberId, commentId, commentRequest);
        return ApiResponse.toResponseEntity(SuccessCode.OK, updatedComment);
    }

    //댓글 삭제(소프트)
    @DeleteMapping("/post/{commentId}")
    public ResponseEntity<ApiResponse<String>> delete(
            @AuthenticationPrincipal Long memberId,
            @PathVariable Long commentId) {
        commentService.deletePostComments(memberId, commentId);
        return ApiResponse.toResponseEntity(SuccessCode.RESOURCE_DELETED, "댓글이 삭제되었습니다.");
    }

    //댓글 삭제(소프트)
    @DeleteMapping("/qna/{commentId}")
    public ResponseEntity<ApiResponse<String>> deleteQnaComment(
            @AuthenticationPrincipal Long memberId,
            @PathVariable Long commentId) {
        commentService.deleteQnaComments(memberId, commentId);
        return ApiResponse.toResponseEntity(SuccessCode.RESOURCE_DELETED, "댓글이 삭제되었습니다.");
    }

    //단건 조회
    @GetMapping("/{commentId}")
    public ResponseEntity<ApiResponse<CommentResponseDto>> getById(
            @PathVariable Long commentId) {
        CommentResponseDto comment = commentService.getById(commentId);
        return ApiResponse.toResponseEntity(SuccessCode.OK, comment);
    }

    //특정 포스트의 원댓글 목록(페이징)
    @GetMapping("/post/{postId}")
    public ResponseEntity<ApiResponse<List<CommentResponseDto>>> getCommentsByPost(
            @PathVariable Long postId,
            Pageable pageable) {
        List<CommentResponseDto> comments = commentService.getCommentsByPostId(postId, pageable);
        return ApiResponse.toResponseEntity(SuccessCode.OK, comments);
    }

    //대댓글 목록
    @GetMapping("/{commentId}/replies")
    public ResponseEntity<ApiResponse<List<CommentResponseDto>>> getReplies(
            @PathVariable Long commentId) {
        List<CommentResponseDto> replies = commentService.getReplies(commentId);
        return ApiResponse.toResponseEntity(SuccessCode.OK, replies);
    }
}
