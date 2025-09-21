package com.eclipse.domain.quiz.dto;

import com.eclipse.domain.course.entity.Course;
import com.eclipse.domain.member.entity.Member;
import com.eclipse.domain.quiz.entity.Quiz;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class QuizCreateRequestDto {

    private Long courseId;
    @NotBlank(message = "문제 내용은 비어있을 수 없습니다.")
    private String question;
    @NotBlank(message = "정답은 비어있을 수 없습니다.")
    private String answer;
    @NotBlank(message = "선택지1은 비어있을 수 없습니다.")
    private String choice1;
    @NotBlank(message = "선택지2은 비어있을 수 없습니다.")
    private String choice2;
    @NotBlank(message = "선택지3은 비어있을 수 없습니다.")
    private String choice3;
    @NotBlank(message = "선택지4은 비어있을 수 없습니다.")
    private String choice4;
    @NotBlank(message = "선택지5은 비어있을 수 없습니다.")
    private String choice5;

    public Quiz toEntity(Member member, Course course) {
        return Quiz.builder()
                .course(course)
                .member(member)
                .question(this.question)
                .answer(this.answer)
                .choice1(this.choice1)
                .choice2(this.choice2)
                .choice3(this.choice3)
                .choice4(this.choice4)
                .choice5(this.choice5)
                .build();
    }

}
