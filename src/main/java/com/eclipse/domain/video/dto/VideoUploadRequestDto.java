package com.eclipse.domain.video.dto;

import com.eclipse.domain.member.entity.Member;
import com.eclipse.domain.video.entity.Video;
import lombok.*;

@Getter
@Setter
@Builder
public class VideoUploadRequestDto {

    private String title;
    private String url;
    private String description;
    private Integer weekNumber;

    public Video toEntity(String url, Member professorEntity) {
        return Video.builder()
                .title(this.title)
                .url(url)
                .description(this.description)
                .weekNumber(this.weekNumber)
                .professor(professorEntity)
                .build();
    }
}
