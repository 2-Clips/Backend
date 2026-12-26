package com.eclipse.domain.post.service;

import com.eclipse.domain.member.entity.Member;
import com.eclipse.domain.member.repository.MemberRepository;
import com.eclipse.domain.post.dto.*;
import com.eclipse.domain.post.entity.*;
import com.eclipse.domain.post.file.PostFileCleanup;
import com.eclipse.domain.post.file.PostFileCleanup.UploadTicket;
import com.eclipse.domain.post.repository.jpa.PostRepository;
import com.eclipse.global.response.ErrorCode;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;

/** DB에서만 일한다. 템플릿 경계 안에서는 외부 저장소/검색 I/O를 수행하지 않는다. */
@Service
public class PostWriteTransactions {
    public record Plan(Long postId, Long userId, Long version, String s3Id, List<UploadTicket> tickets) { }
    public record Saved(PostResponseDto response, PostDocument document, List<String> cleanupIds) { }

    private final PostRepository posts;
    private final MemberRepository members;
    private final PostFileCleanup cleanup;
    private final TransactionTemplate transaction;
    @PersistenceContext private EntityManager entityManager;

    @Autowired
    public PostWriteTransactions(PostRepository posts, MemberRepository members, PostFileCleanup cleanup, PlatformTransactionManager manager) {
        this.posts = posts;
        this.members = members;
        this.cleanup = cleanup;
        this.transaction = new TransactionTemplate(manager);
    }

    public PostWriteTransactions(PostRepository posts, MemberRepository members, PostFileCleanup cleanup,
                                 PlatformTransactionManager manager, EntityManager entityManager) {
        this(posts, members, cleanup, manager);
        this.entityManager = entityManager;
    }

    public Plan prepare(Long postId, Long userId, int fileCount) {
        PostFileCleanup.requireNoTransaction();
        return execute(status -> {
            // OSIV가 같은 EntityManager를 유지하더라도 이전 요청 단계의 캐시를 재사용하지 않는다.
            entityManager.clear();
            Long version = null;
            String s3Id = UUID.randomUUID().toString();
            if (postId == null) member(userId);
            else {
                Post post = owned(postId, userId);
                version = post.getVersion();
                if (post.getS3Id() != null && !post.getS3Id().isBlank()) s3Id = post.getS3Id();
            }
            String token = UUID.randomUUID().toString();
            var now = cleanup.now();
            List<UploadTicket> tickets = new ArrayList<>();
            for (int i = 0; i < fileCount; i++) tickets.add(cleanup.addUpload("post_images/" + s3Id + "/" + UUID.randomUUID(), token, now));
            return new Plan(postId, userId, version, s3Id, List.copyOf(tickets));
        });
    }

    public Saved create(Plan plan, PostCreateDto dto) {
        PostFileCleanup.requireNoTransaction();
        return execute(status -> {
            entityManager.clear();
            Member member = member(plan.userId());
            cleanup.adopt(plan.tickets());
            Post post = Post.builder().member(member).s3Id(plan.s3Id()).title(dto.getTitle()).caption(dto.getCaption())
                    .mediaItems(plan.tickets().stream().map(UploadTicket::url).toList())
                    .hashtags(dto.getHashtags() == null ? Set.of() : dto.getHashtags())
                    .mentions(dto.getMentions() == null ? Set.of() : dto.getMentions())
                    .visibility(dto.getVisibility() == null ? VisibilityType.PUBLIC : dto.getVisibility())
                    .commentsEnabled(dto.getCommentsEnabled() == null || dto.getCommentsEnabled())
                    .likesVisible(dto.getLikesVisible() == null || dto.getLikesVisible()).build();
            posts.saveAndFlush(post);
            return new Saved(PostResponseDto.from(post), PostDocument.from(post), List.of());
        });
    }

    public Saved update(Plan plan, PostUpdateDto dto) {
        PostFileCleanup.requireNoTransaction();
        return execute(status -> {
            entityManager.clear();
            Post post = owned(plan.postId(), plan.userId());
            if (!Objects.equals(post.getVersion(), plan.version())) throw new ObjectOptimisticLockingFailureException(Post.class, post.getId());
            cleanup.adopt(plan.tickets());
            List<String> old = List.copyOf(post.getMediaItems());
            List<String> cleanupIds = List.of();
            if (!plan.tickets().isEmpty()) {
                post.setS3Id(plan.s3Id());
                post.setMediaItems(plan.tickets().stream().map(UploadTicket::url).toList());
                cleanupIds = cleanup.retireTasks(post, old);
            }
            apply(post, dto);
            posts.saveAndFlush(post);
            return new Saved(PostResponseDto.from(post), PostDocument.from(post), cleanupIds);
        });
    }

    public List<String> delete(Long postId, Long userId) {
        PostFileCleanup.requireNoTransaction();
        return execute(status -> {
            entityManager.clear();
            Post post = owned(postId, userId);
            List<String> ids = cleanup.retireTasks(post, List.copyOf(post.getMediaItems()));
            posts.delete(post);
            posts.flush();
            return ids;
        });
    }

    private <T> T execute(org.springframework.transaction.support.TransactionCallback<T> action) {
        try { return transaction.execute(action); }
        catch (jakarta.persistence.OptimisticLockException failure) {
            throw new org.springframework.orm.jpa.JpaOptimisticLockingFailureException(failure);
        }
    }

    private Member member(Long id) {
        return members.findById(id).orElseThrow(() -> new IllegalArgumentException(ErrorCode.MEMBER_NOT_FOUND.getMessage()));
    }
    private Post owned(Long id, Long userId) {
        Post post = posts.findById(id).orElseThrow(() -> new IllegalArgumentException(ErrorCode.POST_NOT_FOUND.getMessage()));
        if (!post.getMember().getId().equals(userId)) throw new IllegalArgumentException(ErrorCode.BAD_REQUEST.getMessage());
        return post;
    }
    private static void apply(Post post, PostUpdateDto dto) {
        if (dto == null) return;
        if (dto.getTitle() != null) post.setTitle(dto.getTitle());
        if (dto.getCaption() != null) post.setCaption(dto.getCaption());
        if (dto.getHashtags() != null) post.setHashtags(dto.getHashtags());
        if (dto.getMentions() != null) post.setMentions(dto.getMentions());
        if (dto.getVisibility() != null) post.setVisibility(dto.getVisibility());
        if (dto.getCommentsEnabled() != null) post.setCommentsEnabled(dto.getCommentsEnabled());
        if (dto.getLikesVisible() != null) post.setLikesVisible(dto.getLikesVisible());
    }
}
