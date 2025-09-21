package com.eclipse.domain.assignment.controller;


import com.eclipse.domain.assignment.dto.AssignmentAddRequestDto;
import com.eclipse.domain.assignment.dto.AssignmentAddResponseDto;
import com.eclipse.domain.assignment.dto.AssignmentResponseDto;
import com.eclipse.domain.assignment.service.AssignmentService;
import com.eclipse.global.response.ApiResponse;
import com.eclipse.global.response.SuccessCode;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/assignments")
@RequiredArgsConstructor
public class AssignmentController {

    private final AssignmentService assignmentService;

    @PostMapping("/create/{courseId}")
    public ResponseEntity<ApiResponse<AssignmentAddResponseDto>> createAssignment(
            @AuthenticationPrincipal Long userId,
            @PathVariable Long courseId,
            @RequestBody AssignmentAddRequestDto assignmentAddRequestDto) {
        AssignmentAddResponseDto response = assignmentService.createAssignment(userId, courseId, assignmentAddRequestDto);
        return ApiResponse.toResponseEntity(SuccessCode.OK, response);
    }

    @DeleteMapping("/{assignmentId}")
    public ResponseEntity<ApiResponse<Void>> deleteAssignment(
            @AuthenticationPrincipal Long userId, @PathVariable Long assignmentId) {
        assignmentService.deleteAssignment(userId, assignmentId);
        return ApiResponse.toResponseEntity(SuccessCode.OK, null);
    }

    @GetMapping("/course/{courseId}")
    public ResponseEntity<ApiResponse<List<AssignmentResponseDto>>> getAllAssignments(
            @PathVariable Long courseId, @AuthenticationPrincipal Long userId) {
        List<AssignmentResponseDto> response = assignmentService.getAssignmentsByCourseId(userId, courseId);
        return ApiResponse.toResponseEntity(SuccessCode.OK, response);
    }

    @GetMapping("/{assignmentId}")
    public ResponseEntity<ApiResponse<AssignmentResponseDto>> getAssignmentById(
            @PathVariable Long assignmentId, @AuthenticationPrincipal Long userId) {
        AssignmentResponseDto response = assignmentService.getAssignmentById(userId, assignmentId);
        return ApiResponse.toResponseEntity(SuccessCode.OK, response);
    }


}
