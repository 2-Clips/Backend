package com.eclipse.global.filter;

import com.eclipse.global.service.CustomUserDetailsService;
import com.eclipse.global.token.JwtAuthenticationToken;
import com.eclipse.global.util.JwtUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.apache.catalina.User;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;

@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtUtil jwtUtil;
    private final CustomUserDetailsService userDetailsService;
    private final ObjectMapper objectMapper;

    /**
     * JWT 인증 필터
     * 요청당 한 번망 실행되도록 보장하고 모든 API 요청에 대해 JWT 인증을 수행합니다.
     * HTTP 요청 헤더에서 JWT를 추출하고, 유효성을 검사하여 인증 정보를 SecurityContext에 저장합니다.
     */
    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String token = request.getHeader("Authorization");

        if (token != null && token.startsWith("Bearer ")){
            token = token.substring(7);
            try {
                if (jwtUtil.validateToken(token)) {
                    Long memberId = jwtUtil.extractMemberId(token);
                    UserDetails userDetails = userDetailsService.loadUserById(memberId);

                    JwtAuthenticationToken authentication =
                            new JwtAuthenticationToken(userDetails, token, userDetails.getAuthorities());
                    SecurityContextHolder.getContext().setAuthentication(authentication);
                }
            } catch (ExpiredJwtException e) {
                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                response.setContentType("application/json");
                objectMapper.writeValue(response.getWriter(),
                        Map.of("status", 401, "message", "Access Token Expired"));
                return;
            } catch (JwtException e) {
                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                response.setContentType("application/json");
                objectMapper.writeValue(response.getWriter(),
                        Map.of("status", 401, "message", "Invalid JWT"));
                return;
            }
        }
    }
}
