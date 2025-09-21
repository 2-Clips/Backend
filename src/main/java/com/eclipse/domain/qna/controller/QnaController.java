package com.eclipse.domain.qna.controller;


import com.eclipse.domain.post.dto.PostCreateDto;
import com.eclipse.domain.post.dto.PostResponseDto;
import com.eclipse.domain.qna.dto.QnaCreateRequestDto;
import com.eclipse.domain.qna.dto.QnaResponseDto;
import com.eclipse.domain.qna.dto.QnaUpdateRequestDto;
import com.eclipse.domain.qna.service.QnaService;
import com.eclipse.global.response.ApiResponse;
import com.eclipse.global.response.SuccessCode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;

@RestController
@RequestMapping("/api/qna")
@RequiredArgsConstructor
public class QnaController {

    private final QnaService qnaService;
    private final ObjectMapper objectMapper;

    @PostMapping(value = "/create/{courseId}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<QnaResponseDto>> createQna(
            @AuthenticationPrincipal Long userId,
            @PathVariable Long courseId,
            @RequestPart("userData") String userDataJson,
            @RequestPart(value = "mediaFiles", required = false)List<MultipartFile> mediaFiles) throws IOException {
        QnaCreateRequestDto createDto = objectMapper.readValue(userDataJson, QnaCreateRequestDto.class);
        QnaResponseDto newQna = qnaService.createQna(courseId, createDto, userId, mediaFiles);
        return ApiResponse.toResponseEntity(SuccessCode.CREATED, newQna);
    }

    @PutMapping(value = "/update/{qnaId}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<QnaResponseDto>> updateQna(
            @AuthenticationPrincipal Long userId,
            @PathVariable Long qnaId,
            @RequestPart("userData") String userDataJson,
            @RequestPart(value = "mediaFiles", required = false)List<MultipartFile> mediaFiles) throws IOException {
        QnaUpdateRequestDto updateDto = objectMapper.readValue(userDataJson, QnaUpdateRequestDto.class);
        QnaResponseDto updatedQna = qnaService.updateQna(qnaId, updateDto, userId, mediaFiles);
        return ApiResponse.toResponseEntity(SuccessCode.OK, updatedQna);
    }

    @DeleteMapping("/delete/{qnaId}")
    public ResponseEntity<ApiResponse<String>> deleteQna(
            @AuthenticationPrincipal Long userId,
            @PathVariable Long qnaId) {
        qnaService.deleteQna(qnaId, userId);
        return ApiResponse.toResponseEntity(SuccessCode.RESOURCE_DELETED, "QnA가 삭제되었습니다.");
    }

    @GetMapping("/{qnaId}")
    public ResponseEntity<ApiResponse<QnaResponseDto>> getQnaById(
            @AuthenticationPrincipal Long userId,
            @PathVariable Long qnaId) {
        QnaResponseDto qna = qnaService.getQnaById(userId, qnaId);
        return ApiResponse.toResponseEntity(SuccessCode.OK, qna);
    }

    @GetMapping("/course/{courseId}")
    public ResponseEntity<ApiResponse<List<QnaResponseDto>>> getQnasByCourse(
            @AuthenticationPrincipal Long userId,
            @PathVariable Long courseId) {
        List<QnaResponseDto> qnas = qnaService.getQnaByCourseId(userId, courseId);
        return ApiResponse.toResponseEntity(SuccessCode.OK, qnas);
    }
}
