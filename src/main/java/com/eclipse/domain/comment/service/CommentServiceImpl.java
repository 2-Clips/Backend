package com.eclipse.domain.comment.service;

import com.eclipse.domain.comment.dto.CommentCreateDto;
import com.eclipse.domain.comment.dto.CommentResponseDto;
import com.eclipse.domain.comment.dto.CommentUpdateDto;
import com.eclipse.domain.comment.entity.Comment;
import com.eclipse.domain.comment.repository.CommentRepository;
import com.eclipse.domain.member.entity.Member;
import com.eclipse.domain.member.repository.MemberRepository;
import com.eclipse.domain.post.entity.Post;
import com.eclipse.domain.post.entity.PostDocument;
import com.eclipse.domain.post.repository.elasticsearch.PostElasticSearchRepository;
import com.eclipse.domain.post.repository.jpa.PostRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static java.util.stream.Collectors.toList;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CommentServiceImpl implements CommentService {

    private final CommentRepository commentRepository;
    private final MemberRepository memberRepository;
    private final PostRepository postRepository;

    /**
     * 댓글 작성
     */
    @Override
    @Transactional
    public CommentResponseDto create(Long memberId, CommentCreateDto dto) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new IllegalArgumentException("사용자를 찾을 수 없습니다."));

        Post post = postRepository.findById(dto.getPostId())
                .orElseThrow(() -> new IllegalArgumentException("게시글을 찾을 수 없습니다."));

        Comment parent = null;
        if(dto.getParentId() != null) {
            parent = commentRepository.findById(dto.getParentId())
                    .orElseThrow(() -> new IllegalArgumentException("부모 댓글을 찾을 수 없습니다."));
            if(!parent.getPost().getId().equals(post.getId())) {
                throw new IllegalArgumentException("부모 댓글이 게시글과 일치하지 않습니다.");
            }
        }

        Comment comment = Comment.builder()
                .post(post)
                .member(member)
                .content(dto.getContent())
                .mentions(dto.getMentions())
                .build();

        if(parent != null) {
            comment.setParent(parent);
            parent.increaseReplyCount();
            commentRepository.save(comment);
        }

        Comment savedComment = commentRepository.save(comment);

        // 포스트 댓글 수 증가
        post.incrementCommentCount();
        postRepository.save(post);

        return CommentResponseDto.from(savedComment);
    }

    /**
     * 댓글 수정
     */
    @Override
    @Transactional
    public CommentResponseDto update(Long memberId, Long commentId, CommentUpdateDto dto) {
        Comment comment = commentRepository.findById(commentId)
                .orElseThrow(() -> new IllegalArgumentException("댓글을 찾을 수 없습니다."));

        // 작성자 확인
        Long authorId = comment.getMember().getId();
        System.out.println("Comment author ID: " + authorId);

        if (!comment.getMember().getId().equals(memberId)) {
            throw new IllegalArgumentException("본인이 작성한 댓글만 수정할 수 있습니다.");
        }

        if(dto.getContent() != null) comment.setContent(dto.getContent());
        if(dto.getMentions() != null && !dto.getMentions().isEmpty()){
            comment.setMentions(dto.getMentions());
            comment.getMentions().addAll(dto.getMentions());
        }

        return CommentResponseDto.from(comment);
    }

    /**
     * 댓글 삭제(소프트)
     */
    @Override
    @Transactional
    public void delete(Long memberId, Long commentId) {
        Comment comment = commentRepository.findById(commentId)
                .orElseThrow(() -> new IllegalArgumentException("댓글을 찾을 수 없습니다."));

        if(!comment.getMember().getId().equals(memberId)) {
            throw new IllegalArgumentException("본인이 작성한 댓글만 삭제할 수 있습니다.");
        }

        comment.markAsDeleted();
        comment.setContent("[삭제된 댓글입니다]");
        comment.setMentions(null);

        if(comment.getParent() != null) {
            comment.getParent().decrementReplyCount();
        }

        commentRepository.save(comment);
        Post post = comment.getPost();
        post.decrementCommentCount();
        postRepository.save(post);
    }

    /**
     * 단건 조회
     */
    @Override
    public CommentResponseDto getById(Long commentId) {
        Comment comment = commentRepository.findById(commentId)
                .orElseThrow(() -> new IllegalArgumentException("댓글을 찾을 수 없습니다."));
        return CommentResponseDto.from(comment);
    }

    /**
     * 특정 포스트의 원댓글 목록(페이징)
     */
    @Override
    public List<CommentResponseDto> getCommentsByPostId(Long postId, Pageable pageable) {
        return commentRepository
                .findByPost_IdAndParentIsNullAndDeletedAtIsNull(postId, pageable).stream().map(CommentResponseDto::from)
                .collect(toList());
    }

    /**
     * 대댓글 목록
     */
    @Override
    public List<CommentResponseDto> getReplies(Long parentId) {
        return commentRepository
                .findByParent_IdAndDeletedAtIsNullOrderByCreatedAtAsc(parentId)
                .stream().map(CommentResponseDto::from)
                .collect(toList());
    }
}
