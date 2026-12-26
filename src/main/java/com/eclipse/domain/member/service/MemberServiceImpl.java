package com.eclipse.domain.member.service;

import com.eclipse.domain.member.dto.reqeust.MemberLoginRequestDto;
import com.eclipse.domain.member.dto.reqeust.MemberSignUpRequestDto;
import com.eclipse.domain.member.dto.response.*;
import com.eclipse.domain.member.entity.Member;
import com.eclipse.domain.member.repository.MemberRepository;
import com.eclipse.domain.s3.S3UploadUtil;
import com.eclipse.global.exception.ApiException;
import com.eclipse.global.response.ErrorCode;
import com.eclipse.global.security.JwtTokenProvider;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.concurrent.CompletableFuture;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MemberServiceImpl implements MemberService{

    @Value("${app.profile-image-prefix:profile_images/}")
    private String profileImagePrefix;
    private final MemberRepository memberRepository;
    private final JwtTokenProvider jwtTokenProvider;
    private final PasswordEncoder passwordEncoder;
    private final S3UploadUtil s3UploadUtil;

    /**
     * 회원가입
     */
    @Transactional
    public CompletableFuture<MemberSignUpResponseDto> signUp(MemberSignUpRequestDto requestDto, MultipartFile profileImage) {
        //이메일 중복 확인
        if(memberRepository.findByEmail(requestDto.getEmail()).isPresent()) {
            throw new ApiException(ErrorCode.EMAIL_ALREADY_EXISTS);
        }

        //닉네임 중복 확인
        if(memberRepository.findByNickName(requestDto.getNickName()).isPresent()) {
            throw new ApiException(ErrorCode.NICKNAME_ALREADY_EXISTS);
        }

        //학번 중복 확인
        if(memberRepository.findByStudentId(requestDto.getStudentId()).isPresent()) {
            throw new ApiException(ErrorCode.STUDENT_ID_ALREADY_EXISTS);
        }

        //비밀번호 암호화
        String encodedPassword = passwordEncoder.encode(requestDto.getPassword());

        String pathPrefix = profileImagePrefix + requestDto.getNickName();
        String defaultImageUrl = "";
        CompletableFuture<String> profileImageUrlFuture = s3UploadUtil.uploadImageAsync(profileImage, pathPrefix, defaultImageUrl);

        return profileImageUrlFuture.thenApply(profileImageUrl -> {
            Member member = requestDto.toEntity(encodedPassword, profileImageUrl);
            memberRepository.save(member);
            return new MemberSignUpResponseDto(member.getId(), member.getEmail(), member.getName(), member.getNickName(), member.getProfileImageUrl());
        });
    }

    /**
     * 이메일 중복 체크
     */
    @Override
    public EmailCheckResponseDto checkEmail(String email) {
        boolean exists = memberRepository.findByEmail(email).isPresent();

        if (exists) {
            throw new ApiException(ErrorCode.EMAIL_ALREADY_EXISTS, new EmailCheckResponseDto(false));
        }

        return new EmailCheckResponseDto(true);
    }

    @Override
    public MemberLoginResult login(MemberLoginRequestDto requestDto) {
        //이메일로 유저 조회
        Member member = memberRepository.findByEmail(requestDto.getEmail())
                .orElseThrow(() -> new ApiException(ErrorCode.MEMBER_NOT_FOUND, "존재하지 않는 이메일입니다."));

        //비밀번호 일치 확인
        if (!passwordEncoder.matches(requestDto.getPassword(), member.getPassword())) {
            throw new ApiException(ErrorCode.INVALID_PASSWORD, "비밀번호가 맞지 않습니다.");
        }

        //JWT 생성
        String token = jwtTokenProvider.generateToken(member.getId());

        MemberLoginResponseDto memberInfo = new MemberLoginResponseDto(member.getEmail(), member.getName());

        //사용자 정보 함께 응답
        return new MemberLoginResult(token, memberInfo);
    }

    @Override
    public MemberInfoResponseDto getMemberInfoById(Long memberId){
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new ApiException(ErrorCode.MEMBER_NOT_FOUND, "해당 사용자가 존재하지 않습니다."));

        return MemberInfoResponseDto.builder()
                .id(member.getId())
                .email(member.getEmail())
                .name(member.getName())
                .nickName(member.getNickName())
                .school(member.getSchool())
                .department(member.getDepartment())
                .studentId(member.getStudentId())
                .profileImageUrl(member.getProfileImageUrl())
                .build();
    }

    @PostConstruct
    public void insertDummyMember() {
        // 더미 회원 데이터 삽입
        if (memberRepository.count() == 0) {
            Member dummyMember = Member.builder()
                    .name("더미 사용자")
                    .email("dummy@dummy.com")
                    .password(passwordEncoder.encode("dummyPassword"))
                    .nickName("dummyUser")
                    .school("더미대학교")
                    .department("더미학부")
                    .studentId("20230001")
                    .profileImageUrl("https://example.com/dummy-profile.jpg")
                    .build();
            memberRepository.save(dummyMember);
        }
    }
    }
