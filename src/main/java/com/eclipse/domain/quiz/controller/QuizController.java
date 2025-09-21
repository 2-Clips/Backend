package com.eclipse.domain.quiz.controller;

import com.eclipse.domain.quiz.dto.QuizCreateRequestDto;
import com.eclipse.domain.quiz.dto.QuizResponseDto;
import com.eclipse.domain.quiz.dto.QuizUpdateRequestDto;
import com.eclipse.domain.quiz.service.QuizService;
import com.eclipse.global.response.ApiResponse;
import com.eclipse.global.response.SuccessCode;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/quiz")
@RequiredArgsConstructor
public class QuizController {

    private final QuizService quizService;

    @PostMapping("/create/{courseId}")
    public ResponseEntity<ApiResponse<QuizResponseDto>> createQuiz(
            @AuthenticationPrincipal Long memberId,
            @PathVariable Long courseId,
            @RequestBody @Valid QuizCreateRequestDto requestDto){
        QuizResponseDto responseDto = quizService.createQuiz(memberId, courseId, requestDto);
        return ApiResponse.toResponseEntity(SuccessCode.CREATED, responseDto);
    }

    @PutMapping("update/{quizId}")
    public ResponseEntity<ApiResponse<QuizResponseDto>> updateQuiz(
            @AuthenticationPrincipal Long memberId,
            @PathVariable Long quizId,
            @RequestBody QuizUpdateRequestDto requestDto) {
        QuizResponseDto responseDto = quizService.updateQuiz(memberId, quizId, requestDto);
        return ApiResponse.toResponseEntity(SuccessCode.OK, responseDto);
    }

    @DeleteMapping("/delete/{quizId}")
    public ResponseEntity<ApiResponse<String>> deleteQuiz(
            @AuthenticationPrincipal Long memberId,
            @PathVariable Long quizId) {
        quizService.deleteQuiz(memberId, quizId);
        return ApiResponse.toResponseEntity(SuccessCode.RESOURCE_DELETED, "퀴즈가 삭제되었습니다.");
    }

    @GetMapping("/course/{courseId}")
    public ResponseEntity<ApiResponse<List<QuizResponseDto>>> getAllQuizzesByCourse(
            @AuthenticationPrincipal Long memberId,
            @PathVariable Long courseId) {
        List<QuizResponseDto> responseDtoList = quizService.getAllQuizzesByCourse(memberId, courseId);
        return ApiResponse.toResponseEntity(SuccessCode.OK, responseDtoList);
    }

    @GetMapping("/{quizId}")
    public ResponseEntity<ApiResponse<QuizResponseDto>> getQuizById(
            @AuthenticationPrincipal Long memberId,
            @PathVariable Long quizId) {
        QuizResponseDto responseDto = quizService.getQuizById(memberId, quizId);
        return ApiResponse.toResponseEntity(SuccessCode.OK, responseDto);
    }
}
