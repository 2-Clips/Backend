package com.eclipse.domain.follow.controller;


import com.eclipse.domain.follow.dto.FollowResponseDto;
import com.eclipse.domain.follow.dto.FollowerResponseDto;
import com.eclipse.domain.follow.dto.FollowingResponseDto;
import com.eclipse.domain.follow.dto.UnfollowResponseDto;
import com.eclipse.domain.follow.service.FollowService;
import com.eclipse.domain.member.entity.Member;
import com.eclipse.global.response.ApiResponse;
import com.eclipse.global.response.SuccessCode;
import io.jsonwebtoken.JwtException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/follow")
@RequiredArgsConstructor
public class FollowController {

    private final FollowService followService;

    @PostMapping("/{targetId}")
    public ResponseEntity<ApiResponse<FollowResponseDto>> follow(
            @AuthenticationPrincipal Long userId,
            @PathVariable Long targetId){
        FollowResponseDto followResponseDto = followService.follow(userId, targetId);
        return ApiResponse.toResponseEntity(SuccessCode.OK, followResponseDto);
    }

    @DeleteMapping("/{targetId}")
    public ResponseEntity<ApiResponse<UnfollowResponseDto>> unfollow(
            @AuthenticationPrincipal Long userId,
            @PathVariable Long targetId){
        UnfollowResponseDto response = followService.unfollow(userId, targetId);
        return ApiResponse.toResponseEntity(SuccessCode.OK, response);
    }

    @GetMapping("/followers/{targetId}")
    public ResponseEntity<ApiResponse<List<FollowerResponseDto>>> getFollowers(@PathVariable Long targetId){
        List<FollowerResponseDto> followers = followService.getFollowers(targetId);
        return ApiResponse.toResponseEntity(SuccessCode.OK, followers);
    }

    @GetMapping("/following/{targetId}")
    public ResponseEntity<ApiResponse<List<FollowingResponseDto>>> getFollowing(@PathVariable Long targetId){
        List<FollowingResponseDto> followings = followService.getFollowing(targetId);
        return ApiResponse.toResponseEntity(SuccessCode.OK, followings);
    }
}
