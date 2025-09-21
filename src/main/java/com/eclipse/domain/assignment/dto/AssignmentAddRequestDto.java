package com.eclipse.domain.assignment.dto;


import com.eclipse.domain.assignment.entity.Assignment;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class AssignmentAddRequestDto {

    @NotBlank(message = "과제 제목은 필수 입력값입니다.")
    private String title;

    @NotBlank(message = "과제 설명은 필수 입력값입니다.")
    private String description;

    private LocalDateTime startTime;

    @NotNull(message = "과제 마감 시간은 필수 입력값입니다.")
    private LocalDateTime endTime;

    private Long courseId;

    private Long professorId;

    public Assignment toEntity(LocalDateTime startTime) {
        return Assignment.builder()
                .title(this.title)
                .description(this.description)
                .startTime(startTime)
                .endTime(this.endTime)
                .build();
    }

}
