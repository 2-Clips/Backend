package com.eclipse.domain.like.repository;

import com.eclipse.domain.comment.entity.Comment;
import com.eclipse.domain.like.entity.CommentLike;
import com.eclipse.domain.member.entity.Member;
import com.eclipse.domain.post.entity.Post;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface CommentLikeRepository extends JpaRepository<CommentLike, Long> {

    Optional<CommentLike> findByCommentAndMember(Comment comment, Member member);
}
