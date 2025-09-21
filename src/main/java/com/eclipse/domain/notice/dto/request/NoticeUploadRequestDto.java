package com.eclipse.domain.notice.dto.request;

import com.eclipse.domain.course.entity.Course;
import com.eclipse.domain.notice.entity.Notice;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
public class NoticeUploadRequestDto {

    @NotBlank(message = "공지사항 제목은 필수 입력값입니다.")
    private String title;

    @NotBlank(message = "공지사항 내용은 필수 입력값입니다.")
    private String content;

    private LocalDateTime uploadTime;

    public Notice toEntity(LocalDateTime uploadTime, Course course) {
        return Notice.builder()
                .title(this.title)
                .content(this.content)
                .uploadTime(uploadTime)
                .course(course)
                .build();
    }
}
