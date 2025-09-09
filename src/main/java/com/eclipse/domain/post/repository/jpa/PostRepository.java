package com.eclipse.domain.post.repository.jpa;

import com.eclipse.domain.member.entity.Member;
import com.eclipse.domain.post.entity.Post;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PostRepository extends JpaRepository<Post, Long> {
    Page<Post> findByMember(Member member, Pageable pageable);

}
