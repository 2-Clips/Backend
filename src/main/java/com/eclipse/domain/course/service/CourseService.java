package com.eclipse.domain.course.service;

import com.eclipse.domain.course.dto.CourseAddRequestDto;
import com.eclipse.domain.course.dto.CourseResponseDto;
import com.eclipse.domain.course.dto.CourseUpdateRequestDto;
import com.eclipse.domain.course.entity.Course;
import com.eclipse.domain.course.repository.CourseRepository;
import com.eclipse.domain.member.entity.Member;
import com.eclipse.domain.member.repository.MemberRepository;
import com.eclipse.global.exception.ApiException;
import com.eclipse.global.response.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CourseService {

    private final CourseRepository courseRepository;
    private final MemberRepository memberRepository;

    @Transactional
    public CourseResponseDto createCourse(Long memberId, CourseAddRequestDto requestDto) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new ApiException(ErrorCode.MEMBER_NOT_FOUND, "회원 정보를 찾을 수 없습니다."));

        Course course = requestDto.toEntity(member);
        Course savedCourse = courseRepository.save(course);
        return new CourseResponseDto(savedCourse.getId(), savedCourse.getName(), savedCourse.getDescription(), savedCourse.getProfessor().getName());
    }

    @Transactional
    public CourseResponseDto updateCourse(Long memberId, Long courseId, CourseUpdateRequestDto requestDto) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new ApiException(ErrorCode.MEMBER_NOT_FOUND, "회원 정보를 찾을 수 없습니다."));

        Course course = courseRepository.findById(courseId)
                .orElseThrow(() -> new ApiException(ErrorCode.COURSE_NOT_FOUND, "과목 정보를 찾을 수 없습니다."));

        if(!course.getProfessor().getId().equals(member.getId())) {
            throw new ApiException(ErrorCode.FORBIDDEN, "게시자만 수정할 수 있습니다.");
        }

        if (requestDto.getName() != null) {
            course.setName(requestDto.getName());
        }
        if (requestDto.getDescription() != null) {
            course.setDescription(requestDto.getDescription());
        }

        return new CourseResponseDto(course.getId(), course.getName(), course.getDescription(), course.getProfessor().getName());
    }

    public List<CourseResponseDto> getAllCourses(Long memberId) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new ApiException(ErrorCode.MEMBER_NOT_FOUND, "회원 정보를 찾을 수 없습니다."));

        List<Course> courses = courseRepository.findAll();
        return courses.stream()
                .map(course -> new CourseResponseDto(course.getId(), course.getName(), course.getDescription(), course.getProfessor().getName()))
                .toList();
    }

    public CourseResponseDto getCourseById(Long memberId, Long courseId) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new ApiException(ErrorCode.MEMBER_NOT_FOUND, "회원 정보를 찾을 수 없습니다"));

        Course course = courseRepository.findById(courseId)
                .orElseThrow(() -> new ApiException(ErrorCode.COURSE_NOT_FOUND, "과목 정보를 찾을 수 없습니다."));

        return new CourseResponseDto(course.getId(), course.getName(), course.getDescription(), course.getProfessor().getName());
    }

}
