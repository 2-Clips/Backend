package com.eclipse.domain.like.repository;

import com.eclipse.domain.like.entity.PostLike;
import com.eclipse.domain.member.entity.Member;
import com.eclipse.domain.post.entity.Post;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface PostLikeRepository extends JpaRepository<PostLike, Long> {
    Optional<PostLike> findByPostAndMember(Post post, Member member);
    List<PostLike> findByPost(Post post);

    @Modifying
    @Query("DELETE FROM PostLike l WHERE l.post.id = :postId")
    void deleteByPostId(@Param("postId") Long postId);
}
