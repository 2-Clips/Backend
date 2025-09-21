package com.eclipse.domain.qna.dto;


import com.eclipse.domain.comment.entity.Comment;
import com.eclipse.domain.member.entity.Member;
import com.eclipse.domain.qna.entity.Qna;
import lombok.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class QnaResponseDto {

    private Long id;
    private String courseName;
    private String title;
    private String content;
    private List<String> mediaItems;
    private Integer commentCount;
    private Integer viewCount;
    private LocalDateTime createdAt;

    private AuthorDto member;
    private List<CommentDto> comments;

    @Getter
    @Setter
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AuthorDto {
        private Long id;
        private String nickName;
        private String profileImageUrl;
    }

    @Getter
    @Setter
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CommentDto {
        private Long id;
        private Long parentId;
        private Long authorId;
        private String authorNickName;
        private String authorProfileImageUrl;
        private String content;
        private Integer likeCount;
        private Integer replyCount;
        private Set<String> mentions;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;
    }

    public static QnaResponseDto from(Qna qna) {
        return QnaResponseDto.builder()
                .id(qna.getId())
                .courseName(qna.getCourse().getName())
                .title(qna.getTitle())
                .content(qna.getContent())
                .mediaItems(qna.getMediaItems())
                .createdAt(qna.getCreatedAt())
                .member(new AuthorDto(
                        qna.getMember().getId(),
                        qna.getMember().getNickName(),
                        qna.getMember().getProfileImageUrl()
                ))
                .commentCount(qna.getCommentCount())
                .viewCount(qna.getViewCount())
                .build();
    }

    public static QnaResponseDto from(Qna qna, List<Comment> visibleComments) {
        return QnaResponseDto.builder()
                .id(qna.getId())
                .courseName(qna.getCourse().getName())
                .title(qna.getTitle())
                .content(qna.getContent())
                .mediaItems(qna.getMediaItems())
                .createdAt(qna.getCreatedAt())
                .member(new AuthorDto(
                        qna.getMember().getId(),
                        qna.getMember().getNickName(),
                        qna.getMember().getProfileImageUrl()
                ))
                .commentCount(qna.getCommentCount())
                .viewCount(qna.getViewCount())
                .comments(visibleComments.stream().map(comment -> new CommentDto(
                        comment.getId(),
                        comment.getParent() != null ? comment.getParent().getId() : null,
                        comment.getMember().getId(),
                        comment.getMember().getNickName(),
                        comment.getMember().getProfileImageUrl(),
                        comment.getContent(),
                        comment.getLikeCount(),
                        comment.getReplyCount(),
                        comment.getMentions(),
                        comment.getCreatedAt(),
                        comment.getUpdatedAt()
                )).toList())
                .build();
    }
}
