package com.eclipse.domain.post.entity;

import com.eclipse.global.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Id;
import lombok.*;
import org.springframework.data.elasticsearch.annotations.*;
import org.springframework.data.elasticsearch.annotations.DateFormat;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@Document(indexName = "post")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PostDocument {

    @Id
    private String id;

    @Field(type = FieldType.Long)
    private Long postId;

    @Field(type = FieldType.Keyword)
    private String title;

    @Field(type = FieldType.Text, analyzer = "standard")
    private String caption;

    @Field(type = FieldType.Keyword)
    @Builder.Default
    private List<String> mediaItems = new ArrayList<>();

    @Field(type = FieldType.Keyword)
    private String authorNickname;

    @Field(type = FieldType.Long)
    private Long authorId;

    @Field(type = FieldType.Keyword)
    @Builder.Default
    private List<String> hashtags = new ArrayList<>();

    @Field(type = FieldType.Keyword)
    @Builder.Default
    private List<String> mentions = new ArrayList<>();

    @Field(type = FieldType.Integer)
    private Integer likeCount;

    @Field(type = FieldType.Integer)
    private Integer commentCount;

    @Field(type = FieldType.Integer)
    private Integer viewCount;

    @Field(type = FieldType.Keyword)
    private VisibilityType visibility;

    @Field(type = FieldType.Boolean)
    private Boolean deleted;

    @Field(type = FieldType.Text)
    private String hashtagSuggest;

    @Field(type = FieldType.Keyword)
    @Builder.Default
    private List<String> hashtagCompletions = new ArrayList<>();

    // BaseEntity 필드들을 직접 추가
    @Field(type = FieldType.Date, format = DateFormat.date_hour_minute_second)
    private LocalDateTime createdAt;

    @Field(type = FieldType.Date, format = DateFormat.date_hour_minute_second)
    private LocalDateTime updatedAt;

    public static PostDocument from(Post post) {
        PostDocument doc = new PostDocument();
        doc.setPostId(post.getId());
        doc.setCaption(post.getCaption());
        doc.setHashtags(new ArrayList<>(post.getHashtags()));
        doc.setMentions(new ArrayList<>(post.getMentions()));
        doc.setMediaItems(new ArrayList<>(post.getMediaItems()));
        doc.setAuthorNickname(post.getMember().getNickName());
        doc.setAuthorId(post.getMember().getId());
        doc.setLikeCount(post.getLikeCount());
        doc.setCommentCount(post.getCommentCount());
        doc.setViewCount(post.getViewCount());
        doc.setVisibility(post.getVisibility());
        doc.setDeleted(post.isDeleted());
        doc.setCreatedAt(post.getCreatedAt());
        doc.setUpdatedAt(post.getUpdatedAt());

        if(!post.getHashtags().isEmpty()) {
            doc.setHashtagSuggest(String.join(" ", post.getHashtags()));
            doc.setHashtagCompletions(generateHashtagCompletions(post.getHashtags()));
        }
        return doc;
    }

    public static PostDocument fromWithBuilder(Post post) {
        PostDocumentBuilder builder = PostDocument.builder()
                .postId(post.getId())
                .caption(post.getCaption())
                .hashtags(new ArrayList<>(post.getHashtags()))
                .mentions(new ArrayList<>(post.getMentions()))
                .authorNickname(post.getMember().getNickName())
                .authorId(post.getMember().getId())
                .likeCount(post.getLikeCount())
                .commentCount(post.getCommentCount())
                .viewCount(post.getViewCount())
                .visibility(post.getVisibility())
                .deleted(post.isDeleted())
                .createdAt(post.getCreatedAt())
                .updatedAt(post.getUpdatedAt());

        if(!post.getHashtags().isEmpty()) {
            builder.hashtagSuggest(String.join(" ", post.getHashtags()));
            builder.hashtagCompletions(generateHashtagCompletions(post.getHashtags()));
        }
        return builder.build();
    }

    private static List<String> generateHashtagCompletions(Set<String> hashtags) {
        List<String> completions = new ArrayList<>();
        for (String hashtag : hashtags) {
            completions.add(hashtag);
            for(int i = 1; i <= hashtag.length(); i++){
                String prefix = hashtag.substring(0, i);
                if(!completions.contains(prefix)){
                    completions.add(prefix);
                }
            }
        }
        return completions;
    }
}