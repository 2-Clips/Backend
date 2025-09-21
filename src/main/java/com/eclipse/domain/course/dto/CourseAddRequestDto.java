package com.eclipse.domain.course.dto;


import com.eclipse.domain.course.entity.Course;
import com.eclipse.domain.member.entity.Member;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@AllArgsConstructor
public class CourseAddRequestDto {
    @NotBlank(message = "과목의 이름은 필수입니다.")
    private String name;
    @NotBlank(message = "과목의 설명은 필수입니다.")
    private String description;


    public Course toEntity(Member professor) {
        return Course.builder()
                .name(this.name)
                .description(this.description)
                .professor(professor)
                .build();
    }
}
