package com.eclipse.domain.video.controller;


import com.eclipse.domain.member.dto.reqeust.MemberSignUpRequestDto;
import com.eclipse.domain.video.dto.VideoResponseDto;
import com.eclipse.domain.video.dto.VideoUploadRequestDto;
import com.eclipse.domain.video.dto.VideoUploadResponseDto;
import com.eclipse.domain.video.service.VideoService;
import com.eclipse.global.response.ApiResponse;
import com.eclipse.global.response.SuccessCode;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.AllArgsConstructor;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.apache.tomcat.util.http.fileupload.FileUploadBase.MULTIPART;
import static org.springframework.http.MediaType.MULTIPART_FORM_DATA_VALUE;

@RestController
@RequestMapping("/api/videos")
@RequiredArgsConstructor
public class VideoController {

    private final VideoService videoService;

    @PostMapping(value = "/upload/{courseId}", consumes = MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<VideoUploadResponseDto>> uploadVideo(
            @AuthenticationPrincipal Long userId,
            @PathVariable Long courseId,
            @RequestPart(value = "video", required = false) MultipartFile videoFile,
            @RequestPart("videoData") String videoDataJson) throws JsonProcessingException {

        VideoUploadRequestDto request = new ObjectMapper().readValue(videoDataJson, VideoUploadRequestDto.class);
        // 비동기 작업을 기다린 후 결과 반환
        VideoUploadResponseDto response = videoService.uploadVideo(request, videoFile, userId, courseId).join();
        return ApiResponse.toResponseEntity(SuccessCode.OK, response);
    }

    @DeleteMapping("/{videoId}")
    public ResponseEntity<ApiResponse<Void>> deleteVideo(@AuthenticationPrincipal Long userId, @PathVariable Long videoId) {
        videoService.deleteVideo(videoId, userId);
        return ApiResponse.toResponseEntity(SuccessCode.RESOURCE_DELETED, null);
    }

    @GetMapping("/{videoId}")
    public ResponseEntity<ApiResponse<VideoResponseDto>> getVideoById(@PathVariable Long videoId) {
        VideoResponseDto video = videoService.getVideoById(videoId);
        return ApiResponse.toResponseEntity(SuccessCode.OK, video);
    }

    @GetMapping("/course/{courseId}")
    public ResponseEntity<ApiResponse<List<VideoResponseDto>>> getVideosByCourse(@PathVariable Long courseId) {
        List<VideoResponseDto> videos = videoService.getVideosByCourse(courseId);
        return ApiResponse.toResponseEntity(SuccessCode.OK, videos);
    }

    @GetMapping("/course/{courseId}/week/{weekNumber}")
    public ResponseEntity<ApiResponse<List<VideoResponseDto>>> getVideosByCourseAndWeek(@PathVariable Long courseId, @PathVariable Integer weekNumber) {
        List<VideoResponseDto> videos = videoService.getVideosByCourseIdAndWeekNumber(courseId, weekNumber);
        return ApiResponse.toResponseEntity(SuccessCode.OK, videos);
    }


}
