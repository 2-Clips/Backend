package com.eclipse.domain.like.service;

import com.eclipse.domain.like.dto.postlike.PostLikeMemberDto;
import com.eclipse.domain.like.dto.postlike.PostLikeResponseDto;
import com.eclipse.domain.like.dto.postlike.PostLikeToggleResponseDto;
import com.eclipse.domain.like.entity.PostLike;
import com.eclipse.domain.like.repository.PostLikeRepository;
import com.eclipse.domain.member.entity.Member;
import com.eclipse.domain.member.repository.MemberRepository;
import com.eclipse.domain.post.entity.Post;
import com.eclipse.domain.post.repository.jpa.PostRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class PostLikeServiceImpl implements PostLikeService {

    private final PostLikeRepository postLikeRepository;
    private final PostRepository postRepository;
    private final MemberRepository memberRepository;

    @Override
    @Transactional
    public PostLikeToggleResponseDto togglePostLike(Long memberId, Long postId) {
        Post post = postRepository.findById(postId)
                .orElseThrow(() -> new IllegalArgumentException("게시글을 찾을 수 없습니다."));
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new IllegalArgumentException("사용자를 찾을 수 없습니다."));

        PostLike existingLike = postLikeRepository.findByPostAndMember(post, member).orElse(null);
        boolean liked;
        if (existingLike != null) {
            postLikeRepository.delete(existingLike);
            post.decrementLikeCount();
            liked = false;
        } else {
            postLikeRepository.save(new PostLike(post, member));
            post.incrementLikeCount();
            liked = true;
        }

        postRepository.save(post);

        return new PostLikeToggleResponseDto(
                memberId,
                postId,
                liked,
                post.getLikeCount()
        );

    }

    @Override
    public PostLikeResponseDto getPostLikesByBoard(Long postId) {
        Post post = postRepository.findById(postId)
                .orElseThrow(() -> new IllegalArgumentException("게시글을 찾을 수 없습니다."));

        List<PostLikeMemberDto> likeMembers = postLikeRepository.findByPost(post)
                .stream()
                .map(like -> new PostLikeMemberDto(
                        like.getMember().getId(),
                        like.getMember().getNickName(),
                        like.getMember().getProfileImageUrl()))
                .collect(Collectors.toList());

        return new PostLikeResponseDto(post.getId(), post.getLikeCount(), likeMembers);
    }
}
