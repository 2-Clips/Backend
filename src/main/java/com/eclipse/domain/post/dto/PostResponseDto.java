package com.eclipse.domain.post.dto;

import com.eclipse.domain.comment.dto.CommentResponseDto;
import com.eclipse.domain.comment.entity.Comment;
import com.eclipse.domain.post.entity.Post;
import com.eclipse.domain.post.entity.PostDocument;
import com.eclipse.domain.post.entity.VisibilityType;
import lombok.*;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PostResponseDto {
    private Long postId;
    private String title;
    private String caption;
    private List<String> mediaItems;
    private VisibilityType visibility;
    private Integer likeCount;
    private Integer commentCount;
    private Integer shareCount;
    private Integer viewCount;
    private Set<String> hashtags;
    private Set<String> mentions;
    private Boolean commentsEnabled;
    private Boolean likesVisible;
    private LocalDateTime createdAt;
    private LocalDateTime  updatedAt;

    private AuthorDto author;
    private List<CommentDto> comments;

    @Getter
    @Setter
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AuthorDto {
        private Long id;
        private String nickname;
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

    public static PostResponseDto from(Post post) {
        return PostResponseDto.builder()
                .postId(post.getId())
                .title(post.getTitle())
                .caption(post.getCaption())
                .mediaItems(post.getMediaItems())
                .visibility(post.getVisibility())
                .likeCount(post.getLikeCount())
                .commentCount(post.getCommentCount())
                .shareCount(post.getShareCount())
                .viewCount(post.getViewCount())
                .hashtags(post.getHashtags())
                .mentions(post.getMentions())
                .commentsEnabled(post.getCommentsEnabled())
                .likesVisible(post.getLikesVisible())
                .createdAt(post.getCreatedAt())
                .updatedAt(post.getUpdatedAt())
                .author(new AuthorDto(
                        post.getMember().getId(),
                        post.getMember().getNickName(),
                        post.getMember().getProfileImageUrl()))
                // PostResponseDto 기본 생성 시에는 comments 필드를 null로 설정
                .comments(null)
                .build();
    }

    public static PostResponseDto from(Post post, List<Comment> visibleComments) {
        return PostResponseDto.builder()
                .postId(post.getId())
                .title(post.getTitle())
                .caption(post.getCaption())
                .mediaItems(post.getMediaItems())
                .visibility(post.getVisibility())
                .likeCount(post.getLikeCount())
                .commentCount(post.getCommentCount())
                .shareCount(post.getShareCount())
                .viewCount(post.getViewCount())
                .hashtags(post.getHashtags())
                .mentions(post.getMentions())
                .commentsEnabled(post.getCommentsEnabled())
                .likesVisible(post.getLikesVisible())
                .createdAt(post.getCreatedAt())
                .updatedAt(post.getUpdatedAt())
                .author(new AuthorDto(
                        post.getMember().getId(),
                        post.getMember().getNickName(),
                        post.getMember().getProfileImageUrl()))
                .comments(
                        visibleComments.stream()
                                .map(CommentResponseDto::from)
                                .map(c -> new CommentDto(
                                        c.getId(),
                                        c.getParentId(),
                                        c.getAuthorId(),
                                        c.getAuthorNickname(),
                                        c.getAuthorProfileImageUrl(),
                                        c.getContent(),
                                        c.getLikeCount(),
                                        c.getReplyCount(),
                                        c.getMentions(),
                                        c.getCreatedAt(),
                                        c.getUpdatedAt()
                                ))
                                .toList()
                )
                .build();
    }

    public static PostResponseDto fromPostDocument(PostDocument postDocument) {
        return PostResponseDto.builder()
                .postId(postDocument.getPostId())
                .title(postDocument.getTitle())
                .caption(postDocument.getCaption())
                .mediaItems(postDocument.getMediaItems())
                .likeCount(postDocument.getLikeCount())
                .commentCount(postDocument.getCommentCount())
                .viewCount(postDocument.getViewCount())
                .hashtags(new HashSet<>(postDocument.getHashtags()))
                .mentions(new HashSet<>(postDocument.getMentions()))
                .visibility(postDocument.getVisibility())
                .author(new AuthorDto(
                        postDocument.getAuthorId(),
                        postDocument.getAuthorNickname(),
                        null)) // 프로필 이미지 URL은 PostDocument에 없으므로 null로 설정
                // Elasticsearch PostDocument에는 comments 정보가 없으므로 null로 설정
                .comments(null)
                .createdAt(postDocument.getCreatedAt())
                .updatedAt(postDocument.getUpdatedAt())
                .build();
    }
}
