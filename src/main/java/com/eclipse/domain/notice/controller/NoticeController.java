package com.eclipse.domain.notice.controller;


import com.eclipse.domain.notice.dto.request.NoticeUpdateRequestDto;
import com.eclipse.domain.notice.dto.request.NoticeUploadRequestDto;
import com.eclipse.domain.notice.dto.response.NoticeResponseDto;
import com.eclipse.domain.notice.dto.response.NoticeUpdateResponseDto;
import com.eclipse.domain.notice.dto.response.NoticeUploadResponseDto;
import com.eclipse.domain.notice.service.NoticeService;
import com.eclipse.global.response.ApiResponse;
import com.eclipse.global.response.SuccessCode;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Optional;

@RestController
@RequestMapping("/api/notices")
@RequiredArgsConstructor
public class NoticeController {

    private final NoticeService noticeService;

    @PostMapping("/upload/{courseId}")
    public ResponseEntity<ApiResponse<NoticeUploadResponseDto>> uploadNotice(
            @AuthenticationPrincipal Long userId,
            @PathVariable Long courseId,
            @RequestBody @Valid NoticeUploadRequestDto noticeUploadRequestDto
    ) {
        NoticeUploadResponseDto response = noticeService.uploadNotice(userId, courseId, noticeUploadRequestDto);
        return ApiResponse.toResponseEntity(SuccessCode.OK, response);
    }

    @PutMapping("/{noticeId}")
    public ResponseEntity<ApiResponse<NoticeUpdateResponseDto>> updateNotice(
            @AuthenticationPrincipal Long userId,
            @PathVariable Long noticeId,
            @RequestBody NoticeUpdateRequestDto noticeUpdateRequestDto) {

        NoticeUpdateResponseDto response = noticeService.updateNotice(userId, noticeId, noticeUpdateRequestDto);
        return ApiResponse.toResponseEntity(SuccessCode.OK, response);
    }

    @DeleteMapping("/{noticeId}")
    public ResponseEntity<ApiResponse<Void>> deleteNotice(
            @AuthenticationPrincipal Long userId,
            @PathVariable Long noticeId) {
        noticeService.deleteNotice(userId, noticeId);
        return ApiResponse.toResponseEntity(SuccessCode.OK, null);
    }

    @GetMapping("/{noticeId}")
    public ResponseEntity<ApiResponse<Optional<NoticeResponseDto>>> getNotice(@PathVariable Long noticeId) {
        Optional<NoticeResponseDto> response = noticeService.getNoticeById(noticeId);
        return ApiResponse.toResponseEntity(SuccessCode.OK, response);
    }

    @GetMapping("/courses/{courseId}")
    public ResponseEntity<ApiResponse<List<NoticeResponseDto>>> getNoticesByCourse(@PathVariable Long courseId) {
        List<NoticeResponseDto> response = noticeService.getNoticesByCourse(courseId);
        return ApiResponse.toResponseEntity(SuccessCode.OK, response);
    }
}
