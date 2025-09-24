package com.eclipse.domain.shorts.controller;


import com.eclipse.domain.shorts.dto.ShortsListDto;
import com.eclipse.domain.shorts.dto.ShortsRequestDto;
import com.eclipse.domain.shorts.dto.ShortsResponseDto;
import com.eclipse.domain.shorts.service.ShortsService;
import com.eclipse.domain.video.dto.VideoUploadResponseDto;
import com.eclipse.global.response.ApiResponse;
import com.eclipse.global.response.SuccessCode;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

import static org.springframework.http.MediaType.MULTIPART_FORM_DATA_VALUE;

@RestController
@RequestMapping("/api/shorts")
@RequiredArgsConstructor
public class ShortsController {

    private final ShortsService shortsService;

    //시연용 쇼츠 영상 생성 (제목, 설명 모두 포함하여 업로드)
    @PostMapping(value = "/createDemoShorts/{videoId}", consumes = MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<ShortsListDto>> createDemoShorts(
            @AuthenticationPrincipal Long userId,
            @PathVariable Long videoId,
            @RequestPart(value = "shortsData", required = false) String shortsJson,
            @RequestPart(value = "file", required = false) MultipartFile shortsFile) throws JsonProcessingException {

        ShortsRequestDto shortsRequestDto = new ObjectMapper().readValue(shortsJson, ShortsRequestDto.class);
        ShortsListDto newShorts = shortsService.createDemoShorts(userId, shortsFile, shortsRequestDto, videoId).join();
        return ApiResponse.toResponseEntity(SuccessCode.CREATED, newShorts);
    }

    //여기서는 단지 쇼츠 생성 요청을 받고 엔티티에 임시 값을 저장하는 역할만 함
    @PostMapping("/create/{videoId}")
    public ResponseEntity<ApiResponse<List<ShortsResponseDto>>> createShorts(
            @AuthenticationPrincipal Long userId,
            @PathVariable Long videoId){
        List<ShortsResponseDto> shorts = shortsService.createShorts(userId, videoId);
        return ApiResponse.toResponseEntity(SuccessCode.OK, shorts);
    }

    //쇼츠 게시 => title, description 업데이트하고 실제로 게시하는 역할
    @PutMapping("/post/{shortsId}")
    public ResponseEntity<ApiResponse<ShortsListDto>> postShorts(
            @AuthenticationPrincipal Long userId,
            @PathVariable Long shortsId,
            @RequestBody ShortsRequestDto requestDto) {
        ShortsListDto shorts = shortsService.postShorts(requestDto, userId, shortsId);
        return ApiResponse.toResponseEntity(SuccessCode.OK, shorts);
    }

    @DeleteMapping("/delete/{shortsId}")
    public ResponseEntity<ApiResponse<Void>> deleteShorts(
            @AuthenticationPrincipal Long userId,
            @PathVariable Long shortsId) {
        shortsService.deleteShorts(userId, shortsId);
        return ApiResponse.toResponseEntity(SuccessCode.RESOURCE_DELETED, null);
    }

    @GetMapping("/list/{videoId}")
    public ResponseEntity<ApiResponse<List<ShortsListDto>>> getShortsByVideo(
            @PathVariable Long videoId) {
        List<ShortsListDto> shorts = shortsService.getShortsByVideo(videoId);
        return ApiResponse.toResponseEntity(SuccessCode.OK, shorts);
    }

    @GetMapping("/{shortsId}")
    public ResponseEntity<ApiResponse<ShortsListDto>> getShorts(
            @PathVariable Long shortsId) {
        ShortsListDto shorts = shortsService.getShortsById(shortsId);
        return ApiResponse.toResponseEntity(SuccessCode.OK, shorts);
    }

    @GetMapping("/all")
    public ResponseEntity<ApiResponse<List<ShortsListDto>>> getAllShorts(
            @AuthenticationPrincipal Long userId
    ) {
        List<ShortsListDto> trendingShorts = shortsService.getAllShorts(userId);
        return ApiResponse.toResponseEntity(SuccessCode.OK, trendingShorts);
    }

}
