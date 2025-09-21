package com.eclipse.domain.post.dto;
import com.eclipse.domain.post.entity.VisibilityType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.*;

import java.util.List;
import java.util.Set;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PostCreateDto {
    //userDataJson => title, caption, thumbnailUrl, hashtags, mentions, visibility, commentsEnabled, likesVisible
    // mediaItems => List<MediaItem>
    @NotBlank(message= "제목은 필수 입력값입니다.")
    @Size(max = 100, message = "제목은 최대 100자까지 입력 가능합니다.")
    private String title;

    @Size(max = 2200, message = "캡션은 2200자까지 입력 가능합니다.")
    private String caption;

    private List<String> mediaItems;
    private Set<String> hashtags;
    private Set<String> mentions;
    private VisibilityType visibility;
    private Boolean commentsEnabled;
    private Boolean likesVisible;
}
