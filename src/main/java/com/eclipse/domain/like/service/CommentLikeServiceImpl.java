package com.eclipse.domain.like.service;

import com.eclipse.domain.comment.entity.Comment;
import com.eclipse.domain.comment.repository.CommentRepository;
import com.eclipse.domain.like.dto.commentlike.CommentLikeToggleResponseDto;
import com.eclipse.domain.like.entity.CommentLike;
import com.eclipse.domain.like.repository.CommentLikeRepository;
import com.eclipse.domain.member.entity.Member;
import com.eclipse.domain.member.repository.MemberRepository;
import com.eclipse.domain.post.repository.jpa.PostRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CommentLikeServiceImpl implements CommentLikeService {

    private final CommentRepository commentRepository;
    private final MemberRepository memberRepository;
    private final PostRepository postRepository;
    private final CommentLikeRepository commentLikeRepository;

    @Override
    @Transactional
    public CommentLikeToggleResponseDto toggleCommentLike(Long commentId, Long memberId) {
        Comment comment = commentRepository.findById(commentId)
                .orElseThrow(() -> new IllegalArgumentException("댓글을 찾을 수 없습니다."));
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new IllegalArgumentException("사용자를 찾을 수 없습니다."));

        CommentLike existingCommentLike = commentLikeRepository.findByCommentAndMember(comment, member).orElse(null);

        boolean liked;
        if (existingCommentLike != null) {
            commentLikeRepository.delete(existingCommentLike);
            comment.decrementLikeCount();
            liked = false;
        } else {
            commentLikeRepository.save(new CommentLike(comment, member));
            comment.incrementLikeCount();
            liked = true;
        }

        commentRepository.save(comment);
        postRepository.save(comment.getPost());

        return new CommentLikeToggleResponseDto(
                memberId,
                commentId,
                liked,
                comment.getLikeCount()
        );
    }
}
