package com.eclipse.domain.post.repository.jpa;

import com.eclipse.domain.member.entity.Member;
import com.eclipse.domain.post.entity.Post;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PostRepository extends JpaRepository<Post, Long> {
    @org.springframework.data.jpa.repository.Query(value = "select exists(select 1 from post where jsonb_exists(media_items, :url))", nativeQuery = true)
    boolean referencesMedia(@org.springframework.data.repository.query.Param("url") String url);

    Page<Post> findByMember(Member member, Pageable pageable);

}
