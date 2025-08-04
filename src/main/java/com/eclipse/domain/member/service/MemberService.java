package com.eclipse.domain.member.service;

import com.eclipse.domain.member.dto.reqeust.MemberLoginRequestDto;
import com.eclipse.domain.member.dto.reqeust.MemberSignUpRequestDto;
import com.eclipse.domain.member.dto.response.EmailCheckResponseDto;
import com.eclipse.domain.member.dto.response.MemberInfoResponseDto;
import com.eclipse.domain.member.dto.response.MemberLoginResult;
import com.eclipse.domain.member.dto.response.MemberSignUpResponseDto;
import org.springframework.web.multipart.MultipartFile;

import java.util.concurrent.CompletableFuture;

public interface MemberService {

    CompletableFuture<MemberSignUpResponseDto> signUp(MemberSignUpRequestDto requestDto, MultipartFile profileImage);
    EmailCheckResponseDto checkEmail(String email);
    MemberLoginResult login(MemberLoginRequestDto requestDto);
    MemberInfoResponseDto getMemberInfoById(Long userId);
}
