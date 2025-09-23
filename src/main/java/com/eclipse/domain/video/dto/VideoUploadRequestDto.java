package com.eclipse.domain.video.dto;

import com.eclipse.domain.course.entity.Course;
import com.eclipse.domain.member.entity.Member;
import com.eclipse.domain.video.entity.Video;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class VideoUploadRequestDto {

    @NotBlank(message = "영상 제목은 필수입니다.")
    private String title;
    private String description;
    @NotNull(message = "주차는 필수입니다.")
    private Integer weekNumber;

    public Video toEntity(String url, Member professorEntity, Course course) {
        return Video.builder()
                .title(this.title)
                .url(url)
                .description(this.description)
                .weekNumber(this.weekNumber)
                .professor(professorEntity)
                .course(course)
                .build();
    }
}
