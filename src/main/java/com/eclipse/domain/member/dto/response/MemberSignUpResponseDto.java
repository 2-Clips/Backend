package com.eclipse.domain.member.dto.response;

import com.eclipse.domain.member.entity.Member;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class MemberSignUpResponseDto {
    private Long id;
    private String email;
    private String name;
    private String nickName;
    private String profileImageUrl;

    public static MemberSignUpResponseDto from(Member member){
        return new MemberSignUpResponseDto(member.getId(), member.getEmail(), member.getName(), member.getNickName(), member.getProfileImageUrl());
    }
}
