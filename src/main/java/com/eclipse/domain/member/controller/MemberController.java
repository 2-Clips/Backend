package com.eclipse.domain.member.controller;

import com.eclipse.domain.member.dto.reqeust.MemberSignUpRequestDto;
import com.eclipse.domain.member.dto.response.EmailCheckResponseDto;
import com.eclipse.domain.member.dto.response.MemberSignUpResponseDto;
import com.eclipse.domain.member.service.MemberServiceImpl;
import com.eclipse.global.exception.ApiException;
import com.eclipse.global.response.ApiResponse;
import com.eclipse.global.response.ErrorCode;
import com.eclipse.global.response.SuccessCode;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.concurrent.CompletableFuture;

import static org.springframework.http.MediaType.MULTIPART_FORM_DATA_VALUE;

@RestController
@RequestMapping("/api/members")
@RequiredArgsConstructor
public class MemberController {
    private final MemberServiceImpl memberService;

    @PostMapping(value = "/signup", consumes = MULTIPART_FORM_DATA_VALUE)
    public CompletableFuture<ResponseEntity<ApiResponse<MemberSignUpResponseDto>>> registerUser(
            @RequestPart(value = "profileImage", required = false) MultipartFile profileImage,
            @RequestPart("userData") String userDataJson) throws JsonProcessingException {

        MemberSignUpRequestDto request = new ObjectMapper().readValue(userDataJson, MemberSignUpRequestDto.class);
        return memberService.signUp(request, profileImage)
                .thenApply(response -> ApiResponse.toResponseEntity(SuccessCode.CREATED, response));
    }


    @GetMapping("/check-email")
    public ApiResponse<EmailCheckResponseDto> checkEmail(@RequestParam String email) {
        if(email == null || !email.contains("@")) {
            throw new ApiException(ErrorCode.BAD_REQUEST, "이메일 형식이 유효하지 않습니다.");
        }

        EmailCheckResponseDto response = memberService.checkEmail(email);
        return ApiResponse.onSuccessWithMessage(response, "사용가능한 이메일입니다.");
    }

}
