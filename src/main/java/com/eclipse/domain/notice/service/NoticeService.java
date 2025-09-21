package com.eclipse.domain.notice.service;


import com.eclipse.domain.course.entity.Course;
import com.eclipse.domain.course.repository.CourseRepository;
import com.eclipse.domain.member.entity.Member;
import com.eclipse.domain.member.repository.MemberRepository;
import com.eclipse.domain.notice.dto.request.NoticeUpdateRequestDto;
import com.eclipse.domain.notice.dto.request.NoticeUploadRequestDto;
import com.eclipse.domain.notice.dto.response.NoticeResponseDto;
import com.eclipse.domain.notice.dto.response.NoticeUpdateResponseDto;
import com.eclipse.domain.notice.dto.response.NoticeUploadResponseDto;
import com.eclipse.domain.notice.entity.Notice;
import com.eclipse.domain.notice.repository.NoticeRepository;
import com.eclipse.global.exception.ApiException;
import com.eclipse.global.response.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class NoticeService {

    private final NoticeRepository noticeRepository;
    private final CourseRepository courseRepository;
    private final MemberRepository memberRepository;

    @Transactional
    public NoticeUploadResponseDto uploadNotice(Long memberId, Long courseId, NoticeUploadRequestDto requestDto) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new ApiException(ErrorCode.MEMBER_NOT_FOUND, "회원 정보를 찾을 수 없습니다."));

        Course course = courseRepository.findById(courseId)
                .orElseThrow(() -> new ApiException(ErrorCode.COURSE_NOT_FOUND, "과목 정보를 찾을 수 없습니다."));

        LocalDateTime uploadTime = LocalDateTime.now();
        Notice entity = requestDto.toEntity(uploadTime, course);
        Notice savedNotice = noticeRepository.save(entity);
        return new NoticeUploadResponseDto(savedNotice.getId(), savedNotice.getTitle(), savedNotice.getContent(), savedNotice.getUploadTime(), savedNotice.getCourse().getName());
    }

    @Transactional
    public NoticeUpdateResponseDto updateNotice(Long memberId, Long noticeId, NoticeUpdateRequestDto requestDto) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new ApiException(ErrorCode.MEMBER_NOT_FOUND, "회원 정보를 찾을 수 없습니다."));

        Notice notice = noticeRepository.findById(noticeId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOTICE_NOT_FOUND, "공지사항 정보를 찾을 수 없습니다."));

        if (requestDto.getTitle() != null) {
            notice.setTitle(requestDto.getTitle());
        }
        if (requestDto.getContent() != null) {
            notice.setContent(requestDto.getContent());
        }

        Notice updatedNotice = noticeRepository.save(notice);
        return new NoticeUpdateResponseDto(updatedNotice.getId(), updatedNotice.getTitle(), updatedNotice.getContent(), updatedNotice.getUploadTime(), updatedNotice.getCourse().getName());
    }

    @Transactional
    public void deleteNotice(Long memberId, Long noticeId) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new ApiException(ErrorCode.MEMBER_NOT_FOUND, "회원 정보를 찾을 수 없습니다."));

        Notice notice = noticeRepository.findById(noticeId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOTICE_NOT_FOUND, "공지사항 정보를 찾을 수 없습니다."));

        if(!notice.getCourse().getProfessor().getId().equals(member.getId())) {
            throw new ApiException(ErrorCode.FORBIDDEN, "게시자만 삭제할 수 있습니다.");
        }

        noticeRepository.delete(notice);
    }

    public Optional<NoticeResponseDto> getNoticeById(Long noticeId) {
        Notice notice = noticeRepository.findById(noticeId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOTICE_NOT_FOUND, "공지사항 정보를 찾을 수 없습니다."));

        return Optional.of(new NoticeResponseDto(notice.getId(), notice.getTitle(), notice.getContent(), notice.getUploadTime(), notice.getCourse().getName()));
    }

    public List<NoticeResponseDto> getNoticesByCourse(Long courseId) {
        Course course = courseRepository.findById(courseId)
                .orElseThrow(() -> new ApiException(ErrorCode.COURSE_NOT_FOUND, "과목 정보를 찾을 수 없습니다."));

        List<Notice> notices = noticeRepository.findByCourseId(courseId);
        return notices.stream()
                .map(notice -> new NoticeResponseDto(notice.getId(), notice.getTitle(), notice.getContent(), notice.getUploadTime(), notice.getCourse().getName()))
                .toList();
    }
}
