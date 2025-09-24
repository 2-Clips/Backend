package com.eclipse.domain.shorts.dto;


import com.eclipse.domain.member.entity.Member;
import com.eclipse.domain.shorts.entity.Shorts;
import com.eclipse.domain.video.entity.Video;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class ShortsRequestDto {

    @NotBlank(message = "쇼츠 영상 제목은 필수입니다.")
    private String title;
    @NotBlank(message = "쇼츠 영상 설명은 필수입니다.")
    private String description;

    public Shorts toEntity(String url, String s3Id, Member member, Video video){
        return Shorts.builder()
                .title(this.title)
                .description(this.description)
                .url(url)
                .s3Id(s3Id)
                .member(member)
                .video(video)
                .build();
    }
}
