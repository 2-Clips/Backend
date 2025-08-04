package com.eclipse.domain.member.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
@AllArgsConstructor
public class MemberInfoResponseDto {
    // 이름 이메일 닉네임 학교 학부 학번 프사
    private Long id;
    private String name;
    private String email;
    private String nickName;
    private String school;
    private String department;
    private String studentId;
    private String profileImageUrl;
    private String createdAt;
    private String updatedAt;
}
