package com.eclipse.domain.member.dto.reqeust;

import com.eclipse.domain.member.entity.Member;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class MemberSignUpRequestDto {
    // 이름 이메일 닉네임 학교 학부 학번 프사
    @NotBlank(message = "이메일은 필수 항목입니다.")
    @Email(message = "이메일 형식이 올바르지 않습니다.")
    private String email;

    @NotBlank(message = "이름은 필수 항목입니다.")
    private String name;

    @NotBlank(message = "비밀번호는 필수 항목입니다.")
    private String password;

    @NotBlank(message = "닉네임은 필수 항목입니다.")
    private String nickName;

    @NotBlank(message = "학교는 필수 항목입니다.")
    private String school;

    @NotBlank(message = "학부는 필수 항목입니다.")
    private String department;

    @NotBlank(message = "학번은 필수 항목입니다.")
    private String studentId;

    public Member toEntity(String encodedPassword, String profileImageUrl){
        return Member.builder()
                .email(this.email)
                .password(encodedPassword)
                .name(this.name)
                .nickName(this.nickName)
                .school(this.school)
                .department(this.department)
                .studentId(this.studentId)
                .profileImageUrl(profileImageUrl)
                .build();
    }
}
