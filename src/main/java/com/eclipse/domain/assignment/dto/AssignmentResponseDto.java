package com.eclipse.domain.assignment.dto;


import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class AssignmentResponseDto {

    private Long id;
    private String title;
    private String description;
    private String courseName;
    private String professorName;
    private LocalDateTime startTime;
    private LocalDateTime endTime;


}
