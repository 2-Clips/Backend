package com.eclipse.domain.comment.dto;

import com.eclipse.domain.comment.entity.Comment;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.Set;

@Getter
@Setter
@AllArgsConstructor
@Builder
public class CommentResponseDto {
    private Long id;
    private Long postId;
    private Long qnaId;
    private Long parentId;
    private Long authorId;
    private String authorNickname;
    private String authorProfileImageUrl;
    private String content;
    private Integer likeCount;
    private Integer replyCount;
    private Set<String> mentions;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public static CommentResponseDto from(Comment comment) {
        return CommentResponseDto.builder()
                .id(comment.getId())
                .postId(comment.getPost() != null ? comment.getPost().getId() : null)
                .qnaId(comment.getQna() != null ? comment.getQna().getId() : null)
                .parentId(comment.getParent() != null ? comment.getParent().getId() : null)
                .authorId(comment.getMember().getId())
                .authorNickname(comment.getMember().getNickName())
                .authorProfileImageUrl(comment.getMember().getProfileImageUrl())
                .content(comment.getContent())
                .likeCount(comment.getLikeCount())
                .replyCount(comment.getReplyCount())
                .mentions(comment.getMentions())
                .createdAt(comment.getCreatedAt())
                .updatedAt(comment.getUpdatedAt())
                .build();
    }
}
