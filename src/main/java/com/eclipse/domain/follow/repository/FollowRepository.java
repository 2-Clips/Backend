package com.eclipse.domain.follow.repository;

import com.eclipse.domain.follow.entity.Follow;
import com.eclipse.domain.member.entity.Member;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface FollowRepository extends JpaRepository<Follow, Long> {

    List<Follow> findByFollower(Member member);

    List<Follow> findByFollowing(Member member);

    Optional<Follow> findByFollowerAndFollowing(Member follower, Member following);

    Integer countByFollower(Member follower);
    Integer countByFollowing(Member following);
}
