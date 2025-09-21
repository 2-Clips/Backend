package com.eclipse.global.config;

import com.eclipse.domain.comment.entity.Comment;
import com.eclipse.domain.comment.repository.CommentRepository;
import com.eclipse.domain.like.entity.CommentLike;
import com.eclipse.domain.like.entity.PostLike;
import com.eclipse.domain.like.repository.CommentLikeRepository;
import com.eclipse.domain.like.repository.PostLikeRepository;
import com.eclipse.domain.member.entity.Member;
import com.eclipse.domain.member.repository.AdminMemberRepository;
import com.eclipse.domain.member.repository.MemberRepository;
import com.eclipse.domain.post.entity.Post;
import com.eclipse.domain.post.entity.PostDocument;
import com.eclipse.domain.post.entity.VisibilityType;
import com.eclipse.domain.post.repository.elasticsearch.PostElasticSearchRepository;
import com.eclipse.domain.post.repository.jpa.PostRepository;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Component
@RequiredArgsConstructor
@Transactional
public class DummyDataInitializer implements ApplicationRunner {

    private final MemberRepository memberRepository;
    private final AdminMemberRepository adminMemberRepository;
    private final PostRepository postRepository;
    private final PostElasticSearchRepository postElasticSearchRepository;
    private final PostLikeRepository postLikeRepository;
    private final CommentRepository commentRepository;
    private final CommentLikeRepository commentLikeRepository;
    private final PasswordEncoder passwordEncoder;

    @Override
    public void run(ApplicationArguments args) {
        // 초기화 순서: ES -> Likes -> Comments -> Posts (FK 역참조 방지)
        postElasticSearchRepository.deleteAll();
        postLikeRepository.deleteAll();
        commentLikeRepository.deleteAll();
        commentRepository.deleteAll();
        postRepository.deleteAll();

        // (선택) 모든 테이블 IDENTITY/SEQUENCE 리셋이 필요하면 각 테이블 전용 native 쿼리를 준비해서 모두 호출하세요.
        adminMemberRepository.truncateRestartIdentity();

        // ===== 멤버 =====
        Member dummyMember2 = memberRepository.findByEmail("dummy2@dummy.com").orElseGet(() ->
                memberRepository.save(Member.builder()
                        .name("더미 사용자 2")
                        .email("dummy2@dummy.com")
                        .password(passwordEncoder.encode("dummyPassword2"))
                        .nickName("dummyUser2")
                        .school("더미대학교")
                        .department("더미학부")
                        .studentId("20250002")
                        .profileImageUrl("https://example.com/dummy-profile2.jpg")
                        .build())
        );

        Member dummyMember3 = memberRepository.findByEmail("dummy3@dummy.com").orElseGet(() ->
                memberRepository.save(Member.builder()
                        .name("더미 사용자 3")
                        .email("dummy3@dummy.com")
                        .password(passwordEncoder.encode("dummyPassword3"))
                        .nickName("dummyUser3")
                        .school("더미대학교")
                        .department("더미학부")
                        .studentId("20250003")
                        .profileImageUrl("https://example.com/dummy-profile3.jpg")
                        .build())
        );

        Member dummyMember4 = memberRepository.findByEmail("dummy4@dummy.com").orElseGet(() ->
                memberRepository.save(Member.builder()
                        .name("더미 사용자 4")
                        .email("dummy4@dummy.com")
                        .password(passwordEncoder.encode("dummyPassword4"))
                        .nickName("dummyUser4")
                        .school("더미대학교")
                        .department("더미학부")
                        .studentId("20250004")
                        .profileImageUrl("https://example.com/dummy-profile4.jpg")
                        .build())
        );

        // ===== 게시글 =====
        Post savedPost1 = postRepository.save(Post.builder()
                .member(dummyMember2)
                .title("테스트 게시물1")
                .caption("테스트 캡션1")
                .mediaItems(new ArrayList<>())
                .s3Id(UUID.randomUUID().toString())
                .hashtags(Set.of("#일상", "#영화"))
                .mentions(Set.of("@dummyUser3"))
                .visibility(VisibilityType.PUBLIC)
                .commentsEnabled(true)
                .likesVisible(true)
                .build());

        Post savedPost2 = postRepository.save(Post.builder()
                .member(dummyMember2)
                .title("테스트 게시물2")
                .caption("테스트 캡션2")
                .mediaItems(new ArrayList<>())
                .s3Id(UUID.randomUUID().toString())
                .hashtags(Set.of("#여행", "#음악"))
                .mentions(Set.of("@dummyUser4"))
                .visibility(VisibilityType.PUBLIC)
                .commentsEnabled(true)
                .likesVisible(true)
                .build());

        Post savedPost3 = postRepository.save(Post.builder()
                .member(dummyMember3)
                .title("테스트 게시물3")
                .caption("테스트 캡션3")
                .mediaItems(new ArrayList<>())
                .s3Id(UUID.randomUUID().toString())
                .hashtags(Set.of("#공부", "#코딩"))
                .mentions(Set.of("@dummyUser4"))
                .visibility(VisibilityType.PUBLIC)
                .commentsEnabled(true)
                .likesVisible(true)
                .build());

        Post savedPost4 = postRepository.save(Post.builder()
                .member(dummyMember4)
                .title("테스트 게시물4")
                .caption("테스트 캡션4")
                .mediaItems(new ArrayList<>())
                .s3Id(UUID.randomUUID().toString())
                .hashtags(Set.of("#스포츠", "#건강"))
                .mentions(Set.of("@dummyUser3", "@dummyUser2"))
                .visibility(VisibilityType.PUBLIC)
                .commentsEnabled(true)
                .likesVisible(true)
                .build());

        // ===== 댓글 (포스트1의 스레드) =====
        // 최상위 댓글: savedPost1의 commentCount +1
        Comment comment1 = commentRepository.save(Comment.builder()
                .post(savedPost1)
                .member(dummyMember2)
                .content("유저4 뭐함?")
                .mentions(Set.of("@dummyUser4"))
                .build());
        savedPost1.incrementCommentCount();
        postRepository.save(savedPost1);

        // 대댓글: 부모(replyCount +1), 포스트(commentCount +1)
        Comment comment2 = commentRepository.save(Comment.builder()
                .post(savedPost1)
                .member(dummyMember4)
                .content("그냥 놀고있음")
                .mentions(Set.of("@dummyUser3"))
                .parent(comment1)
                .build());
        comment1.increaseReplyCount();
        commentRepository.save(comment2);
        savedPost1.incrementCommentCount();
        postRepository.save(savedPost1);

        Comment comment3 = commentRepository.save(Comment.builder()
                .post(savedPost1)
                .member(dummyMember3)
                .content("유저3은 뭐함?")
                .mentions(Set.of("@dummyUser3"))
                .parent(comment1)
                .build());
        comment1.increaseReplyCount();
        commentRepository.save(comment3);
        savedPost1.incrementCommentCount();
        postRepository.save(savedPost1);

        Comment comment4 = commentRepository.save(Comment.builder()
                .post(savedPost1)
                .member(dummyMember2)
                .content("나는 운동중")
                .mentions(Set.of("@dummyUser3"))
                .parent(comment1)
                .build());
        comment1.increaseReplyCount();
        commentRepository.save(comment4);
        savedPost1.incrementCommentCount();
        postRepository.save(savedPost1);
        commentRepository.save(comment1);

        // ===== 댓글 (포스트2의 독립 스레드) =====
        // 최상위 댓글: savedPost2의 commentCount +1
        Comment comment5 = commentRepository.save(Comment.builder()
                .post(savedPost2)
                .member(dummyMember2)
                .content("테스트 댓글")
                .mentions(Set.of("@dummyUser2"))
                .build());
        savedPost2.incrementCommentCount();
        commentRepository.save(comment5);
        postRepository.save(savedPost2);

        // ===== 좋아요 =====
        // 게시글 좋아요(포스트1에 3개)
        postLikeRepository.save(new PostLike(savedPost1, dummyMember2));
        postLikeRepository.save(new PostLike(savedPost1, dummyMember3));
        postLikeRepository.save(new PostLike(savedPost1, dummyMember4));
        savedPost1.setLikeCount(3);
        postRepository.save(savedPost1);

        // 댓글 좋아요
        commentLikeRepository.save(new CommentLike(comment1, dummyMember2));
        comment1.incrementLikeCount();
        commentRepository.save(comment1);

        commentLikeRepository.save(new CommentLike(comment2, dummyMember3));
        comment2.incrementLikeCount();
        commentRepository.save(comment2);

        commentLikeRepository.save(new CommentLike(comment2, dummyMember4));
        comment2.incrementLikeCount();
        commentRepository.save(comment2);

        // ===== Elasticsearch 반영 =====
        postElasticSearchRepository.save(PostDocument.from(savedPost1));
        postElasticSearchRepository.save(PostDocument.from(savedPost2));
        postElasticSearchRepository.save(PostDocument.from(savedPost3));
        postElasticSearchRepository.save(PostDocument.from(savedPost4));
    }
}
