package com.eclipse.domain.post.service;

import com.eclipse.domain.post.dto.PostCreateDto;
import com.eclipse.domain.post.dto.PostResponseDto;
import com.eclipse.domain.post.dto.PostSearchCriteria;
import com.eclipse.domain.post.dto.PostUpdateDto;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

public interface PostService {

    Page<PostResponseDto> getHomeFeed(Long userId, Pageable pageable);
    PostResponseDto createPost(PostCreateDto createRequestDto, Long userId, List<MultipartFile> mediaFiles);
    PostResponseDto updatePost(Long postId, PostUpdateDto dto, Long userId, List<MultipartFile> mediaFiles);
    void deletePost(Long postId, Long userId);
    Page<PostResponseDto> getPostsByMember(Long userId, Long memberId, Pageable pageable);
//    Page<PostResponseDto> getHomeFeed(Long userId, Pageable pageable);

    //검색 및 발견 메서드
    Page<PostResponseDto>  searchPosts(String keyword, Pageable pageable);
    Page<PostResponseDto> advancedSearch(PostSearchCriteria criteria, Pageable pageable);
    Page<PostResponseDto> searchPopularPosts(Integer minLikes, Integer minComments, Integer minViews, Pageable pageable);
    List<String> suggestHashtags(String prefix, int size);
    List<PostResponseDto> findSimilarPosts(Long postId, int size);
    List<Map.Entry<String, Long>> getTrendingHashtags(int size);

    //좋아요, 공유, 조회수
    PostResponseDto getPostAndIncrementView(Long postId);

    //S3 업로드 로직
    CompletableFuture<List<String>> uploadFilesToS3(List<MultipartFile> mediaFiles, String s3Id);
}
