package com.eclipse.domain.comment.repository;

import com.eclipse.domain.comment.entity.Comment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.security.core.parameters.P;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface CommentRepository extends JpaRepository<Comment, Long> {
    // 원댓글(부모가 null)만 페이징 조회, 최신순/오랜된순 정렬은 Pageable로
    Page<Comment> findByPost_IdAndParentIsNullAndDeletedAtIsNull(Long postId, Pageable pageable);
    // 특정 댓글의 대댓글 목록
    List<Comment> findByParent_IdAndDeletedAtIsNullOrderByCreatedAtAsc(Long parentId);

    @Query("""
  select c
  from Comment c
  left join fetch c.member
  left join fetch c.parent
  where c.post.id = :postId
    and (c.deletedAt is null or 
         (c.deletedAt is not null and (select count(r) from Comment r where r.parent = c) > 0))
  order by c.createdAt asc
""")
    List<Comment> findVisibleByPostId(Long postId, int replyCount);

    List<Comment> findByQnaIdAndDeletedAtIsNullOrderByCreatedAtAsc(Long qnaId);
}
