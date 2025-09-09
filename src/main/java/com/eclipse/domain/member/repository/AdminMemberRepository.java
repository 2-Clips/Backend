package com.eclipse.domain.member.repository;

import com.eclipse.domain.member.entity.Member;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface AdminMemberRepository extends JpaRepository<Member, Long> {

    @Modifying
    @Query(value = "TRUNCATE TABLE member RESTART IDENTITY CASCADE", nativeQuery = true)
    void truncateRestartIdentity();
}
