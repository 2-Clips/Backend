package com.eclipse.domain.comment.service;


import com.eclipse.domain.comment.dto.CommentCreateDto;
import com.eclipse.domain.comment.dto.CommentResponseDto;
import com.eclipse.domain.comment.dto.CommentUpdateDto;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;

public interface CommentService {

    CommentResponseDto create(Long memberId, CommentCreateDto dto);
    CommentResponseDto update(Long memberId, Long commentId, CommentUpdateDto dto);
    void delete(Long memberId, Long commentId);

    CommentResponseDto getById(Long commentId);
    List<CommentResponseDto> getCommentsByPostId(Long postId, Pageable pageable);
    List<CommentResponseDto> getReplies(Long parentId);
}
