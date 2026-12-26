package com.eclipse.domain.post.service;

import com.eclipse.domain.comment.entity.Comment;
import com.eclipse.domain.comment.repository.CommentRepository;
import com.eclipse.domain.member.entity.Member;
import com.eclipse.domain.member.repository.MemberRepository;
import com.eclipse.domain.post.dto.PostCreateDto;
import com.eclipse.domain.post.dto.PostResponseDto;
import com.eclipse.domain.post.dto.PostSearchCriteria;
import com.eclipse.domain.post.dto.PostUpdateDto;
import com.eclipse.domain.post.entity.Post;
import com.eclipse.domain.post.entity.PostDocument;
import com.eclipse.domain.post.entity.VisibilityType;
import com.eclipse.domain.post.repository.elasticsearch.PostElasticSearchRepository;
import com.eclipse.domain.post.repository.jpa.PostRepository;
import com.eclipse.domain.post.repository.elasticsearch.PostSearchRepositoryCustom;
import com.eclipse.domain.s3.service.S3AsyncService;
import com.eclipse.global.response.ErrorCode;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import jakarta.annotation.PostConstruct;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

@Transactional(readOnly = true)
public class LegacyPostServiceImpl implements PostService {

    private final S3AsyncService s3AsyncService; // S3 비동기 업로드 서비스
    private final PostRepository postRepository;
    private final MemberRepository memberRepository;
    private final CommentRepository commentRepository;
    private final PostElasticSearchRepository postElasticSearchRepository;
    private final PostSearchRepositoryCustom postSearchRepositoryCustom;

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(LegacyPostServiceImpl.class);

    public LegacyPostServiceImpl(S3AsyncService s3AsyncService, PostRepository postRepository,
            MemberRepository memberRepository, CommentRepository commentRepository,
            PostElasticSearchRepository postElasticSearchRepository, PostSearchRepositoryCustom postSearchRepositoryCustom) {
        this.s3AsyncService = s3AsyncService;
        this.postRepository = postRepository;
        this.memberRepository = memberRepository;
        this.commentRepository = commentRepository;
        this.postElasticSearchRepository = postElasticSearchRepository;
        this.postSearchRepositoryCustom = postSearchRepositoryCustom;
    }

    @Override
    public Page<PostResponseDto> getHomeFeed(Long userId, Pageable pageable) {
        Member member = memberRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException(ErrorCode.MEMBER_NOT_FOUND.getMessage()));

        Page<PostDocument> postDocuments = postElasticSearchRepository.findAllByOrderByCreatedAtDesc(pageable);
        return postDocuments.map(PostResponseDto::fromPostDocument);
    }

    @Override
    @Transactional
    public PostResponseDto createPost(PostCreateDto createDto, Long userId, List<MultipartFile> mediaFiles) {
        Member member = memberRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException(ErrorCode.MEMBER_NOT_FOUND.getMessage()));

        String s3Id = UUID.randomUUID().toString();

        //S3 비동기 업로드
        CompletableFuture<List<String>> uploadFuture = uploadFilesToS3(mediaFiles, s3Id);
        List<String> uploadedUrls = uploadFuture.join();

        Post post = Post.builder()
                .member(member)
                .title(createDto.getTitle())
                .caption(createDto.getCaption())
                .mediaItems(uploadedUrls)
                .s3Id(s3Id)
                .hashtags(createDto.getHashtags())
                .mentions(createDto.getMentions())
                .visibility(createDto.getVisibility())
                .commentsEnabled(createDto.getCommentsEnabled())
                .likesVisible(createDto.getLikesVisible() != null ? createDto.getLikesVisible() : true)
                .build();

        Post savedPost = postRepository.save(post);
        PostDocument postDocument = PostDocument.from(savedPost);
        postElasticSearchRepository.save(postDocument);

        return PostResponseDto.from(savedPost);
    }

    @Override
    @Transactional
    public PostResponseDto updatePost(Long postId, PostUpdateDto dto, Long userId, List<MultipartFile> mediaFiles) {
        Post post = postRepository.findById(postId)
                .orElseThrow(() -> new IllegalArgumentException(ErrorCode.POST_NOT_FOUND.getMessage()));

        if (!post.getMember().getId().equals(userId)) {
            throw new IllegalArgumentException(ErrorCode.BAD_REQUEST.getMessage());
        }

        // 1) 기존 S3 파일은 무조건 선삭제
        String folderPath = "post_images/" + postId + "/";
        List<String> existingFileKeys = s3AsyncService.listFilesInFolder(folderPath);

        CompletableFuture<Void> deleteFuture = existingFileKeys.isEmpty()
                ? CompletableFuture.completedFuture(null)
                : s3AsyncService.deleteFiles(existingFileKeys).exceptionally(ex -> {
            // 로깅만 하고 흐름 계속
            log.warn("S3 기존 이미지 삭제 실패: {}", ex.getMessage());
            return null;
        });

        // 삭제 완료까지 대기 (업로드가 삭제 이후에만 진행되도록)
        deleteFuture.join();

        // 2) 업로드 파일이 있으면 재업로드, 없으면 mediaItems 비움(삭제 상태 유지)
        if (mediaFiles != null && !mediaFiles.isEmpty()) {
            // post.getS3Id() 사용 중이라면, null일 경우 대비해 생성
            if (post.getS3Id() == null || post.getS3Id().isEmpty()) {
                post.setS3Id(UUID.randomUUID().toString());
            }
            CompletableFuture<List<String>> uploadFuture = uploadFilesToS3(mediaFiles, post.getS3Id());
            List<String> uploadedUrls = uploadFuture.join();
            post.setMediaItems(uploadedUrls);
        } else {
            post.setMediaItems(Collections.emptyList());
        }

        // 3) dto 적용
        if (dto != null) {
            if (dto.getTitle() != null) post.setTitle(dto.getTitle());
            if (dto.getCaption() != null) post.setCaption(dto.getCaption());
            if (dto.getHashtags() != null) post.setHashtags(dto.getHashtags());
            if (dto.getMentions() != null) post.setMentions(dto.getMentions());
            if (dto.getVisibility() != null) post.setVisibility(dto.getVisibility());
            if (dto.getCommentsEnabled() != null) post.setCommentsEnabled(dto.getCommentsEnabled());
            if (dto.getLikesVisible() != null) post.setLikesVisible(dto.getLikesVisible());
        }

        Post updatedPost = postRepository.save(post);
        postElasticSearchRepository.save(PostDocument.from(updatedPost));
        return PostResponseDto.from(updatedPost);
    }



    @Override
    @Transactional
    public void deletePost(Long postId, Long userId) {
        Post post = postRepository.findById(postId)
                .orElseThrow(() -> new IllegalArgumentException(ErrorCode.POST_NOT_FOUND.getMessage()));

        if (!post.getMember().getId().equals(userId)) {
            throw new IllegalArgumentException(ErrorCode.BAD_REQUEST.getMessage());
        }

        postRepository.delete(post);

        //ElasticSearch 문서 삭제
        PostDocument postDocument = postElasticSearchRepository.findByPostId(postId);
        if (postDocument != null) {
            postElasticSearchRepository.delete(postDocument);
        }
    }

    /**
     * TODO: 본인의 게시글이면 모두 조회 가능, 다른 사람의 게시글은 공개된 게시글만 조회 가능
     * 특정 사용자의
     */
    @Override
    public Page<PostResponseDto> getPostsByMember(Long userId, Long memberId, Pageable pageable) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new IllegalArgumentException(ErrorCode.MEMBER_NOT_FOUND.getMessage()));

        if(member.getId().equals(userId)) {
            // 본인의 게시글은 모두 조회 가능
            return postElasticSearchRepository.findByAuthorNicknameAndDeletedFalse(member.getNickName(), pageable)
                    .map(PostResponseDto::fromPostDocument);
        }

        Page<PostDocument> posts = postElasticSearchRepository.findByAuthorNicknameAndVisibilityAndDeletedFalse(member.getNickName(), VisibilityType.PUBLIC, pageable);
        return posts.map(PostResponseDto::fromPostDocument);
    }

//    @Override
//    public Page<PostResponseDto> getHomeFeed(Long userId, Pageable pageable) {
//        Member member = memberRepository.findById(userId)
//                .orElseThrow(() -> new IllegalArgumentException(ErrorCode.MEMBER_NOT_FOUND.getMessage()));
//
//        // 홈 피드는 팔로우한 사람들의 공개 게시글과 본인의 게시글을 포함
//        Page<PostDocument> posts = postSearchRepositoryCustom.findHomeFeedPosts(member.getId(), pageable);
//        return posts.map(PostResponseDto::fromPostDocument);
//    }

    @Override
    @Transactional
    public PostResponseDto getPostAndIncrementView(Long postId) {
        Post post = postRepository.findById(postId)
                .orElseThrow(() -> new IllegalArgumentException(ErrorCode.POST_NOT_FOUND.getMessage()));

        post.incrementViewCount();
        postRepository.saveAndFlush(post);

        //ElasticSearch 문서 업데이트
        PostDocument postDocument = postElasticSearchRepository.findByPostId(postId);
        if (postDocument != null) {
            postDocument.setViewCount(post.getViewCount());
            postElasticSearchRepository.save(postDocument);
        }

        List<Comment> visibleComments = commentRepository.findVisibleByPostId(postId, 0);

        return PostResponseDto.from(post, visibleComments);
    }

    //검색 메서드
    @Override
    public Page<PostResponseDto> searchPosts(String keyword, Pageable pageable) {
        Page<PostDocument> postDocuments = postSearchRepositoryCustom.searchPosts(keyword, pageable);
        return postDocuments.map(PostResponseDto::fromPostDocument);
    }

    @Override
    public Page<PostResponseDto> advancedSearch(PostSearchCriteria criteria, Pageable pageable) {
        Page<PostDocument> postDocuments = postSearchRepositoryCustom.searchWithFilters(criteria, pageable);
        return postDocuments.map(PostResponseDto::fromPostDocument);
    }

    @Override
    public Page<PostResponseDto> searchPopularPosts(Integer minLikes, Integer minComments, Integer minViews, Pageable pageable) {
        Page<PostDocument> postDocuments = postSearchRepositoryCustom.searchPopularPosts(minLikes, minComments, minViews, pageable);
        return postDocuments.map(PostResponseDto::fromPostDocument);
    }

    @Override
    public List<String> suggestHashtags(String prefix, int size) {
        return postSearchRepositoryCustom.suggestHashtags(prefix, size);
    }

    @Override
    public List<PostResponseDto> findSimilarPosts(Long postId, int size) {
        Post post = postRepository.findById(postId)
                .orElseThrow(() -> new IllegalArgumentException(ErrorCode.POST_NOT_FOUND.getMessage()));

        List<PostDocument> similarPosts = postSearchRepositoryCustom.findSimilarPosts(postId, size);
        return similarPosts.stream()
                .map(PostResponseDto::fromPostDocument)
                .toList();
    }

    @Override
    public List<Map.Entry<String, Long>> getTrendingHashtags(int size) {
        return postSearchRepositoryCustom.getTrendingHashtags(size);
    }

    @Override
    public CompletableFuture<List<String>> uploadFilesToS3(List<MultipartFile> mediaFiles, String s3Id) {
        if(mediaFiles == null || mediaFiles.isEmpty()) {
            return CompletableFuture.completedFuture(new ArrayList<>());
        }

        List<CompletableFuture<String>> uploadFutures = mediaFiles.stream()
                .map(file -> {
                    String fileName = "post_images/" + s3Id + "/" + System.currentTimeMillis() + "_" + file.getOriginalFilename();
                    try{
                        return s3AsyncService.uploadFile(fileName, file.getBytes(), file.getContentType());
                    } catch (IOException e){
                        return CompletableFuture.<String>failedFuture(new RuntimeException("파일 업로드 실패" + e.getMessage()));
                    }
                })
                .toList();

        return CompletableFuture.allOf(uploadFutures.toArray(new CompletableFuture[0]))
                .thenApply(v -> uploadFutures.stream()
                    .map(CompletableFuture::join)
                    .toList()
                );
    }
}