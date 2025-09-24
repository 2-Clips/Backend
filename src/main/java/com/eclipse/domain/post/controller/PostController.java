package com.eclipse.domain.post.controller;
import com.eclipse.domain.post.dto.PostCreateDto;
import com.eclipse.domain.post.dto.PostResponseDto;
import com.eclipse.domain.post.dto.PostSearchCriteria;
import com.eclipse.domain.post.dto.PostUpdateDto;
import com.eclipse.domain.post.service.PostService;
import com.eclipse.global.response.ApiResponse;
import com.eclipse.global.response.SuccessCode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/posts")
@RequiredArgsConstructor
public class PostController {
    private final PostService postService;
    private final ObjectMapper objectMapper;

    /**
     * form-data 형식으로
     * userDataJson (title, caption, visibility, hashtags, mentions, commentsEnabled, likesVisible)와
     * mediaFiles (List<MultipartFile>)를 받아 게시물을 생성 삭제)
     */

    /*
     * TODO: 홈 화면 피드 목록 (팔로우 중인 회원의 PUBLIC 게시물, 인기 게시물 등)
     */
    @GetMapping("/feed")
    public ResponseEntity<ApiResponse<Page<PostResponseDto>>> getHomeFeed(
            @AuthenticationPrincipal Long userId,
            Pageable pageable) {
        Page<PostResponseDto> feedPosts = postService.getHomeFeed(userId, pageable);
        return ApiResponse.toResponseEntity(SuccessCode.OK, feedPosts);
    }

    //게시물 등록
    @PostMapping(value = "/create", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<PostResponseDto>> createPost(
            @AuthenticationPrincipal Long userId,
            @RequestPart("userData") String userDataJson,
            @RequestPart(value = "mediaFiles", required = false)List<MultipartFile> mediaFiles) throws IOException {
        PostCreateDto createDto = objectMapper.readValue(userDataJson, PostCreateDto.class);
        PostResponseDto newPost = postService.createPost(createDto, userId, mediaFiles);
        return ApiResponse.toResponseEntity(SuccessCode.CREATED, newPost);
    }

    //게시물 수정
    @PutMapping(value = "/{postId}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<PostResponseDto>> updatePost(
            @PathVariable Long postId,
            @AuthenticationPrincipal Long userId,
            @RequestPart(value = "userData", required = false) String userDataJson,
            @RequestPart(value = "mediaFiles", required = false) List<MultipartFile> mediaFiles) throws IOException {
        PostResponseDto updatedPost;
        if (userDataJson != null) {
            PostUpdateDto updateDto = objectMapper.readValue(userDataJson, PostUpdateDto.class);
            updatedPost = postService.updatePost(postId, updateDto, userId, mediaFiles);
        }
        else {
            updatedPost = postService.updatePost(postId, null, userId, mediaFiles);
        }

        return ApiResponse.toResponseEntity(SuccessCode.OK, updatedPost);
    }

    //게시물 삭제
    @DeleteMapping("/{postId}")
    public ResponseEntity<ApiResponse<String>> deletePost(
            @PathVariable Long postId,
            @AuthenticationPrincipal Long userId) {
        postService.deletePost(postId, userId);
        return ApiResponse.toResponseEntity(SuccessCode.RESOURCE_DELETED, "Post deleted successfully");
    }

    //게시물 상세 조회
    @GetMapping("/{postId}")
    public ResponseEntity<ApiResponse<PostResponseDto>> getPost(
            @AuthenticationPrincipal Long userId,
            @PathVariable Long postId) {
        PostResponseDto post = postService.getPostAndIncrementView(postId);
        return ApiResponse.toResponseEntity(SuccessCode.OK, post);
    }

    //특정 회원의 게시물 전체 조회
    @GetMapping("/members/{memberId}")
    public ResponseEntity<ApiResponse<Page<PostResponseDto>>> getPostsByMember(
            @AuthenticationPrincipal Long userId,
            @PathVariable Long memberId,
            Pageable pageable) {
        Page<PostResponseDto> posts = postService.getPostsByMember(userId, memberId, pageable);
        return ApiResponse.toResponseEntity(SuccessCode.OK, posts);
    }

//    //홈 화면 피드 목록
//    @GetMapping("/feed")
//    public ResponseEntity<ApiResponse<Page<PostResponseDto>>> getHomeFeed(
//            @AuthenticationPrincipal Long userId,
//            Pageable pageable) {
//        Page<PostResponseDto> feedPosts = postService.getHomeFeed(userId, pageable);
//        return ApiResponse.toResponseEntity(SuccessCode.OK, feedPosts);
//    }

    //검색 및 발견 엔드포인트
    @GetMapping("/search")
    public ResponseEntity<Page<PostResponseDto>> searchPosts(
            @AuthenticationPrincipal Long userId,
            @RequestParam String keyword,
            Pageable pageable) {
        Page<PostResponseDto> posts = postService.searchPosts(keyword, pageable);
        return ResponseEntity.ok(posts);
    }

    @GetMapping("/search/advanced")
    public ResponseEntity<ApiResponse<Page<PostResponseDto>>> advancedSearch(
            @AuthenticationPrincipal Long userId,
            @RequestBody PostSearchCriteria criteria,
            Pageable pageable) {
        Page<PostResponseDto> posts = postService.advancedSearch(criteria, pageable);
        return ApiResponse.toResponseEntity(SuccessCode.OK, posts);
    }

    @GetMapping("/popular")
    public ResponseEntity<ApiResponse<Page<PostResponseDto>>> searchPopularPosts(
            @AuthenticationPrincipal Long userId,
            @RequestParam(required = false) Integer minLikes,
            @RequestParam(required = false) Integer minComments,
            @RequestParam(required = false) Integer minViews,
            Pageable pageable) {
        Page<PostResponseDto> posts = postService.searchPopularPosts(minLikes, minComments, minViews, pageable);
        return ApiResponse.toResponseEntity(SuccessCode.OK, posts);
    }

    @GetMapping("/hashtags/suggest")
    public ResponseEntity<ApiResponse<List<String>>> suggestHashtags(
            @AuthenticationPrincipal Long userId,
            @RequestParam String prefix,
            @RequestParam(defaultValue = "10") int size) {
        List<String> hashtags = postService.suggestHashtags(prefix, size);
        return ApiResponse.toResponseEntity(SuccessCode.OK, hashtags);
    }

    @GetMapping("/{postId}/similar")
    public ResponseEntity<ApiResponse<List<PostResponseDto>>> getSimilarPosts(
            @AuthenticationPrincipal Long userId,
            @PathVariable Long postId,
            @RequestParam(defaultValue = "5") int size) {
        List<PostResponseDto> similarPosts = postService.findSimilarPosts(postId, size);
        return ApiResponse.toResponseEntity(SuccessCode.OK, similarPosts);
    }

    @GetMapping("/hashtags/trending")
    public ResponseEntity<ApiResponse<List<Map.Entry<String, Long>>>> getTrendingHashtags(
            @AuthenticationPrincipal Long userId,
            @RequestParam(defaultValue = "10") int size) {
        List<Map.Entry<String, Long>> trendingHashtags = postService.getTrendingHashtags(size);
        return ApiResponse.toResponseEntity(SuccessCode.OK, trendingHashtags);
    }

}
