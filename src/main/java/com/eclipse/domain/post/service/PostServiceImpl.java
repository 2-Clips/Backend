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
import com.eclipse.domain.post.file.PostFileCleanup;
import com.eclipse.global.response.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ExecutionException;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.CompletableFuture;

@Slf4j
@Service
@RequiredArgsConstructor
public class PostServiceImpl implements PostService {

    private final PostFileCleanup fileCleanup;
    private final S3AsyncService s3AsyncService; // S3 비동기 업로드 서비스
    private final PostRepository postRepository;
    private final MemberRepository memberRepository;
    private final CommentRepository commentRepository;
    private final PostElasticSearchRepository postElasticSearchRepository;
    private final PostSearchRepositoryCustom postSearchRepositoryCustom;
    private final PostWriteTransactions writes;

    @Override
    @Transactional(readOnly = true)
    public Page<PostResponseDto> getHomeFeed(Long userId, Pageable pageable) {
        Member member = memberRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException(ErrorCode.MEMBER_NOT_FOUND.getMessage()));

        Page<PostDocument> postDocuments = postElasticSearchRepository.findAllByOrderByCreatedAtDesc(pageable);
        return postDocuments.map(PostResponseDto::fromPostDocument);
    }

    @Override
    public PostResponseDto createPost(PostCreateDto dto, Long userId, List<MultipartFile> mediaFiles) {
        PostFileCleanup.requireNoTransaction();
        long started = System.nanoTime();
        var plan = writes.prepare(null, userId, count(mediaFiles));
        PostWriteTransactions.Saved saved;
        try {
            upload(plan, mediaFiles, started);
            saved = writes.create(plan, dto);
        } catch (RuntimeException failure) {
            fileCleanup.abandon(plan.tickets());
            throw failure;
        }
        index(saved.document());
        return saved.response();
    }

    @Override
    public PostResponseDto updatePost(Long postId, PostUpdateDto dto, Long userId, List<MultipartFile> mediaFiles) {
        PostFileCleanup.requireNoTransaction();
        long started = System.nanoTime();
        var plan = writes.prepare(postId, userId, count(mediaFiles));
        PostWriteTransactions.Saved saved;
        try {
            upload(plan, mediaFiles, started);
            saved = writes.update(plan, dto);
        } catch (RuntimeException failure) {
            fileCleanup.abandon(plan.tickets());
            throw failure;
        }
        saved.cleanupIds().forEach(fileCleanup::process);
        index(saved.document());
        return saved.response();
    }

    @Override
    public void deletePost(Long postId, Long userId) {
        PostFileCleanup.requireNoTransaction();
        List<String> ids = writes.delete(postId, userId);
        ids.forEach(fileCleanup::process);
        try {
            PostDocument document = postElasticSearchRepository.findByPostId(postId);
            if (document != null) postElasticSearchRepository.delete(document);
        } catch (RuntimeException failure) {
            log.warn("DB 삭제 후 검색 문서 삭제 실패: postId={}", postId);
        }
    }

    private void upload(PostWriteTransactions.Plan plan, List<MultipartFile> files, long started) {
        if (plan.tickets().isEmpty()) return;
        long deadline = started + TimeUnit.MILLISECONDS.toNanos(fileCleanup.policy().getUploadTimeoutMs());
        for (int i = 0; i < plan.tickets().size(); i++) {
            var ticket = plan.tickets().get(i);
            try {
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0) throw new java.util.concurrent.TimeoutException("전체 업로드 시간 예산 초과");
                MultipartFile file = files.get(i);
                byte[] bytes = file.getBytes();
                remaining = deadline - System.nanoTime();
                if (remaining <= 0) throw new java.util.concurrent.TimeoutException("파일 읽기 후 시간 예산 초과");
                String url = s3AsyncService.uploadFile(ticket.key(), bytes, file.getContentType()).get(remaining, TimeUnit.NANOSECONDS);
                if (!ticket.url().equals(url)) throw new IllegalStateException("저장소 응답의 객체 URL이 계획과 일치하지 않습니다");
            } catch (InterruptedException failure) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("파일 업로드 대기 중단", failure);
            } catch (IOException | ExecutionException | java.util.concurrent.TimeoutException failure) {
                throw new IllegalStateException("파일 업로드 실패 또는 결과 불명", failure);
            }
        }
    }

    private static int count(List<MultipartFile> files) { return files == null ? 0 : files.size(); }
    private void index(PostDocument document) {
        try { postElasticSearchRepository.save(document); }
        catch (RuntimeException failure) { log.warn("DB 커밋 후 검색 색인 실패: postId={}", document.getPostId()); }
    }

    /**
     * TODO: 본인의 게시글이면 모두 조회 가능, 다른 사람의 게시글은 공개된 게시글만 조회 가능
     * 특정 사용자의
     */
    @Override
    @Transactional(readOnly = true)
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
    @Transactional(readOnly = true)
    public Page<PostResponseDto> searchPosts(String keyword, Pageable pageable) {
        Page<PostDocument> postDocuments = postSearchRepositoryCustom.searchPosts(keyword, pageable);
        return postDocuments.map(PostResponseDto::fromPostDocument);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<PostResponseDto> advancedSearch(PostSearchCriteria criteria, Pageable pageable) {
        Page<PostDocument> postDocuments = postSearchRepositoryCustom.searchWithFilters(criteria, pageable);
        return postDocuments.map(PostResponseDto::fromPostDocument);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<PostResponseDto> searchPopularPosts(Integer minLikes, Integer minComments, Integer minViews, Pageable pageable) {
        Page<PostDocument> postDocuments = postSearchRepositoryCustom.searchPopularPosts(minLikes, minComments, minViews, pageable);
        return postDocuments.map(PostResponseDto::fromPostDocument);
    }

    @Override
    @Transactional(readOnly = true)
    public List<String> suggestHashtags(String prefix, int size) {
        return postSearchRepositoryCustom.suggestHashtags(prefix, size);
    }

    @Override
    @Transactional(readOnly = true)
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

    /** 단독 업로드는 참조 채택 프로토콜을 우회하므로 더 이상 허용하지 않는다. HTTP API에는 노출되지 않는다. */
    @Deprecated
    @Override
    public CompletableFuture<List<String>> uploadFilesToS3(List<MultipartFile> files, String s3Id) {
        throw new UnsupportedOperationException("게시글 등록/수정의 업로드 계획을 사용해야 합니다");
    }
}
