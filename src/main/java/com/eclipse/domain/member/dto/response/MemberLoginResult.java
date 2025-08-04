package com.eclipse.domain.member.dto.response;

import lombok.Getter;

@Getter
public class MemberLoginResult {
    private final String token;
    private final MemberLoginResponseDto memberInfo;

    public MemberLoginResult(String token, MemberLoginResponseDto memberInfo){
        this.token = token;
        this.memberInfo = memberInfo;
    }
}
