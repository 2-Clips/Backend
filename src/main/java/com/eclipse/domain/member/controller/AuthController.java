package com.eclipse.domain.member.controller;

import com.eclipse.domain.member.dto.reqeust.MemberLoginRequestDto;
import com.eclipse.domain.member.dto.response.*;
import com.eclipse.domain.member.service.MemberService;
import com.eclipse.global.exception.ApiException;
import com.eclipse.global.response.ApiResponse;
import com.eclipse.global.response.ErrorCode;
import com.eclipse.global.response.SuccessCode;
import com.eclipse.global.security.JwtTokenProvider;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final MemberService memberService;
    private final JwtTokenProvider jwtTokenProvider;

    @PostMapping("/login")
    public ResponseEntity<ApiResponse<MemberLoginResponseDto>> login(
            @RequestBody MemberLoginRequestDto request,
            HttpServletResponse response
    ) {
        MemberLoginResult result = memberService.login(request);
        String token = result.getToken();

        //쿠키 생성 = JWT 토큰을 "accessToken"이라는 이름의 쿠키로 만들어 내림
        ResponseCookie cookie = ResponseCookie.from("accessToken", token)
                .httpOnly(true)
                .secure(false)
                .sameSite("Lax")
                .path("/")
                .maxAge(60 * 60)
                .build();

        //쿠키 헤더에 추가
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());

        //응답에는 사용자 정보만 포함
        return ApiResponse.toResponseEntity(SuccessCode.OK, result.getMemberInfo());
    }

    @PostMapping(value = "/logout")
    public ApiResponse<ResponseEntity<ApiResponse<String>>> logout(@AuthenticationPrincipal Long userId, HttpServletResponse response){
        // 로그아웃 로직은 쿠키를 삭제하는 방식으로 구현
        if (userId == null) {
            throw new ApiException(ErrorCode.UNAUTHORIZED, "로그인 상태가 아닙니다.");
        }

        Cookie cookie = new Cookie("accessToken", "");
        cookie.setMaxAge(0); // 쿠키 만료 시간 설정
        cookie.setPath("/"); // 쿠키의 유효 경로 설정
        cookie.setHttpOnly(true); // JavaScript에서 접근 불가하도록 설정
        response.addCookie(cookie); // 응답에 쿠키 추가

        // 클라이언트 측에서 쿠키를 삭제하도록 안내
        return ApiResponse.onSuccessWithMessage(null, "로그아웃 되었습니다.");
    }

    @GetMapping("/me")
    public ResponseEntity<ApiResponse<MemberInfoResponseDto>> getMyInfo(HttpServletRequest request){
        //쿠키에서 토큰 추출
        String token = jwtTokenProvider.resolveTokenFromCookie(request);

        //토큰 존재 여부 검증
        if (token == null) {
            throw new ApiException(ErrorCode.MISSING_JWT_TOKEN);
        }

        //토큰 유효성 검증
        if(!jwtTokenProvider.validateToken(token)){
            throw new ApiException(ErrorCode.INVALID_JWT_TOKEN);
        }

        //토큰에서 memberId 추출
        Long memberId = jwtTokenProvider.getMemberIdFromToken(token);

        MemberInfoResponseDto memberInfo = memberService.getMemberInfoById(memberId);

        return ApiResponse.toResponseEntity(SuccessCode.OK, memberInfo);
    }
}
