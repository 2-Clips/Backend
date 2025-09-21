package com.eclipse.domain.course.dto;


import com.eclipse.domain.qna.dto.QnaResponseDto;
import com.eclipse.domain.quiz.dto.QuizResponseDto;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class CourseResponseDto {

    private Long id;
    private String name;
    private String description;
    private String professorName;
}
