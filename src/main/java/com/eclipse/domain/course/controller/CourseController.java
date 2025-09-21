package com.eclipse.domain.course.controller;


import com.eclipse.domain.course.dto.CourseAddRequestDto;
import com.eclipse.domain.course.dto.CourseResponseDto;
import com.eclipse.domain.course.dto.CourseUpdateRequestDto;
import com.eclipse.domain.course.service.CourseService;
import com.eclipse.global.response.ApiResponse;
import com.eclipse.global.response.SuccessCode;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/courses")
@RequiredArgsConstructor
public class CourseController {

    private final CourseService courseService;


    @PostMapping("/create")
    public ResponseEntity<ApiResponse<CourseResponseDto>> createCourse(
            @AuthenticationPrincipal Long memberId,
            @RequestBody @Valid CourseAddRequestDto requestDto) {
        CourseResponseDto responseDto = courseService.createCourse(memberId, requestDto);
        return ApiResponse.toResponseEntity(SuccessCode.CREATED, responseDto);
    }

    @PutMapping("/update/{courseId}")
    public ResponseEntity<ApiResponse<CourseResponseDto>> updateCourse(
            @AuthenticationPrincipal Long memberId,
            @PathVariable Long courseId,
            @RequestBody CourseUpdateRequestDto requestDto) {
        CourseResponseDto responseDto = courseService.updateCourse(memberId, courseId, requestDto);
        return ApiResponse.toResponseEntity(SuccessCode.OK, responseDto);
    }

    @GetMapping("/all")
    public ResponseEntity<ApiResponse<List<CourseResponseDto>>> getAllCourse(@AuthenticationPrincipal Long memberId) {
        List<CourseResponseDto> responseDto = courseService.getAllCourses(memberId);
        return ApiResponse.toResponseEntity(SuccessCode.OK, responseDto);
    }

    @GetMapping("/{courseId}")
    public ResponseEntity<ApiResponse<CourseResponseDto>> getCourse(
            @AuthenticationPrincipal Long memberId, @PathVariable Long courseId) {
        CourseResponseDto responseDto = courseService.getCourseById(memberId, courseId);
        return ApiResponse.toResponseEntity(SuccessCode.OK, responseDto);
    }

}
