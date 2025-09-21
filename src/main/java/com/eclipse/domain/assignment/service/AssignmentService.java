package com.eclipse.domain.assignment.service;


import com.eclipse.domain.assignment.dto.AssignmentAddRequestDto;
import com.eclipse.domain.assignment.dto.AssignmentAddResponseDto;
import com.eclipse.domain.assignment.dto.AssignmentResponseDto;
import com.eclipse.domain.assignment.entity.Assignment;
import com.eclipse.domain.assignment.repository.AssignmentRepository;
import com.eclipse.domain.course.entity.Course;
import com.eclipse.domain.course.repository.CourseRepository;
import com.eclipse.domain.member.entity.Member;
import com.eclipse.domain.member.repository.MemberRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AssignmentService {

    private final AssignmentRepository assignmentRepository;
    private final CourseRepository courseRepository;
    private final MemberRepository memberRepository;

    @Transactional
    public AssignmentAddResponseDto createAssignment(Long userId, Long courseId, AssignmentAddRequestDto requestDto) {
        Member member = memberRepository.findById(userId)
                .orElseThrow(() -> new EntityNotFoundException("사용자를 찾을 수 없습니다."));

        Course course = courseRepository.findById(courseId)
                .orElseThrow(() -> new EntityNotFoundException("과목을 찾을 수 없습니다."));

        if (!member.getId().equals(course.getProfessor().getId())) {
            throw new SecurityException("해당 과목에 과제를 추가할 권한이 없습니다.");
        }

        requestDto.setCourseId(courseId);
        requestDto.setProfessorId(member.getId());
        LocalDateTime startTime = LocalDateTime.now();
        requestDto.toEntity(startTime);

        Assignment save = assignmentRepository.save(requestDto.toEntity(startTime));
        save.setCourse(course);
        save.setMember(member);
        return new AssignmentAddResponseDto(save.getId(), requestDto.getTitle(), requestDto.getDescription(), startTime, requestDto.getEndTime(), save.getMember().getName(), save.getCourse().getName());
    }

    @Transactional
    public void deleteAssignment(Long userId, Long assignmentId) {
        Member member = memberRepository.findById(userId)
                .orElseThrow(() -> new EntityNotFoundException("사용자를 찾을 수 없습니다."));

        Assignment assignment = assignmentRepository.findById(assignmentId)
                .orElseThrow(() -> new EntityNotFoundException("과제를 찾을 수 없습니다."));

        if (!assignment.getMember().getId().equals(userId)) {
            throw new SecurityException("해당 과제를 삭제할 권한이 없습니다.");
        }

        assignmentRepository.delete(assignment);
    }

    // 특정 과목의 모든 과제 조회
    public List<AssignmentResponseDto> getAssignmentsByCourseId (Long userId, Long courseId) {
        Member member = memberRepository.findById(userId)
                .orElseThrow(() -> new EntityNotFoundException("사용자를 찾을 수 없습니다."));

        List<Assignment> assignments = assignmentRepository.findByCourseId(courseId);
        return assignments.stream()
                .map(assignment -> new AssignmentResponseDto(
                        assignment.getId(),
                        assignment.getTitle(),
                        assignment.getDescription(),
                        assignment.getCourse().getName(),
                        assignment.getMember().getName(),
                        assignment.getStartTime(),
                        assignment.getEndTime()
                ))
                .toList();
    }

    // 특정 과제 조회
    public AssignmentResponseDto getAssignmentById(Long userId, Long assignmentId) {
        Member member = memberRepository.findById(userId)
                .orElseThrow(() -> new EntityNotFoundException("사용자를 찾을 수 없습니다."));

        Assignment assignment = assignmentRepository.findById(assignmentId)
                .orElseThrow(() -> new EntityNotFoundException("과제를 찾을 수 없습니다."));

        return new AssignmentResponseDto(
                assignment.getId(),
                assignment.getTitle(),
                assignment.getDescription(),
                assignment.getCourse().getName(),
                assignment.getMember().getName(),
                assignment.getStartTime(),
                assignment.getEndTime()
        );
    }
}
