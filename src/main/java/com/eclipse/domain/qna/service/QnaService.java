package com.eclipse.domain.qna.service;
import com.eclipse.domain.comment.entity.Comment;
import com.eclipse.domain.comment.repository.CommentRepository;
import com.eclipse.domain.course.entity.Course;
import com.eclipse.domain.course.repository.CourseRepository;
import com.eclipse.domain.member.entity.Member;
import com.eclipse.domain.member.repository.MemberRepository;
import com.eclipse.domain.qna.dto.QnaCreateRequestDto;
import com.eclipse.domain.qna.dto.QnaResponseDto;
import com.eclipse.domain.qna.dto.QnaUpdateRequestDto;
import com.eclipse.domain.qna.entity.Qna;
import com.eclipse.domain.qna.repository.QnaRepository;
import com.eclipse.domain.s3.service.S3AsyncService;
import com.eclipse.global.exception.ApiException;
import com.eclipse.global.response.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

@Service
@Slf4j
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class QnaService {

    private final CommentRepository commentRepository;
    private final MemberRepository memberRepository;
    private final CourseRepository courseRepository;
    private final QnaRepository qnaRepository;
    private final S3AsyncService s3AsyncService;

    @Transactional
    public QnaResponseDto createQna(Long courseId, QnaCreateRequestDto createDto, Long userId, List<MultipartFile> mediaFiles) {
        Member member = memberRepository.findById(userId)
                .orElseThrow(() -> new ApiException(ErrorCode.MEMBER_NOT_FOUND, "회원 정보를 찾을 수 없습니다."));

        Course course = courseRepository.findById(courseId)
                .orElseThrow(() -> new ApiException(ErrorCode.COURSE_NOT_FOUND, "과목 정보를 찾을 수 없습니다."));

        String s3Id = UUID.randomUUID().toString();

        //S3 비동기 업로드
        CompletableFuture<List<String>> uploadFuture = uploadFilesToS3(mediaFiles, s3Id);
        List<String> uploadedUrls = uploadFuture.join();

        Qna qna = Qna.builder()
                .title(createDto.getTitle())
                .course(course)
                .member(member)
                .s3Id(s3Id)
                .mediaItems(uploadedUrls)
                .content(createDto.getContent())
                .build();

        Qna savedQna = qnaRepository.save(qna);

        return QnaResponseDto.from(savedQna);
    }

    @Transactional
    public QnaResponseDto updateQna(Long qnaId, QnaUpdateRequestDto dto, Long userId, List<MultipartFile> mediaFiles) {
        Member member = memberRepository.findById(userId)
                .orElseThrow(() -> new ApiException(ErrorCode.MEMBER_NOT_FOUND, "회원 정보를 찾을 수 없습니다."));

        Qna qna = qnaRepository.findById(qnaId)
                .orElseThrow(() -> new ApiException(ErrorCode.QNA_NOT_FOUND, "QnA 글을 찾을 수 없습니다."));

        if (!qna.getMember().getId().equals(userId)) {
            throw new ApiException(ErrorCode.BAD_REQUEST, "본인의 글만 수정할 수 있습니다.");
        }

        // 1) 기존 S3 파일은 무조건 선삭제
        String folderPath = "qna_images/" + qnaId + "/";
        List<String> existingFileKeys = s3AsyncService.listFilesInFolder(folderPath);

        CompletableFuture<Void> deleteFuture = existingFileKeys.isEmpty()
                ? CompletableFuture.completedFuture(null)
                : s3AsyncService.deleteFiles(existingFileKeys).exceptionally(ex -> {
            // 로깅만 하고 흐름 계속
            log.warn("S3 기존 이미지 삭제 실패: {}", ex.getMessage());
            return null;
        });

        // 삭제 완료까지 대기 (업로드가 삭제 이후에만 진행되도록)
        deleteFuture.join();

        // 2) 업로드 파일이 있으면 재업로드, 없으면 mediaItems 비움(삭제 상태 유지)
        if (mediaFiles != null && !mediaFiles.isEmpty()) {
            // post.getS3Id() 사용 중이라면, null일 경우 대비해 생성
            if (qna.getS3Id() == null || qna.getS3Id().isEmpty()) {
                qna.setS3Id(UUID.randomUUID().toString());
            }
            CompletableFuture<List<String>> uploadFuture = uploadFilesToS3(mediaFiles, qna.getS3Id());
            List<String> uploadedUrls = uploadFuture.join();
            qna.setMediaItems(uploadedUrls);
        } else {
            qna.setMediaItems(Collections.emptyList());
        }

        // 3) dto 적용
        if (dto != null) {
            if (dto.getTitle() != null) qna.setTitle(dto.getTitle());
            if (dto.getContent() != null) qna.setContent(dto.getContent());
        }

        Qna updatedPost = qnaRepository.save(qna);
        log.info("업데이트 후 mediaItems: {}", qna.getMediaItems());
        return QnaResponseDto.from(updatedPost);
    }

    @Transactional
    public void deleteQna(Long qnaId, Long userId) {
        Member member = memberRepository.findById(userId)
                .orElseThrow(() -> new ApiException(ErrorCode.MEMBER_NOT_FOUND, "회원 정보를 찾을 수 없습니다."));

        Qna qna = qnaRepository.findById(qnaId)
                .orElseThrow(() -> new ApiException(ErrorCode.POST_NOT_FOUND, "QnA 글을 찾을 수 없습니다."));

        if (!qna.getMember().getId().equals(userId)) {
            throw new ApiException(ErrorCode.BAD_REQUEST, "본인의 글만 삭제할 수 있습니다.");
        }

        qnaRepository.delete(qna);
    }

    public QnaResponseDto getQnaById(Long memberId, Long qnaId) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new ApiException(ErrorCode.MEMBER_NOT_FOUND, "회원 정보를 찾을 수 없습니다."));

        Qna qna = qnaRepository.findById(qnaId)
                .orElseThrow(() -> new ApiException(ErrorCode.QNA_NOT_FOUND, "QnA 글을 찾을 수 없습니다."));

        List<Comment> comments = commentRepository.findByQnaIdAndDeletedAtIsNullOrderByCreatedAtAsc(qnaId);

        return QnaResponseDto.from(qna, comments);
    }

    public List<QnaResponseDto> getQnaByCourseId(Long userId, Long courseId) {
        Member member = memberRepository.findById(userId)
                .orElseThrow(() -> new ApiException(ErrorCode.MEMBER_NOT_FOUND, "회원 정보를 찾을 수 없습니다."));

        Course course = courseRepository.findById(courseId)
                .orElseThrow(() -> new ApiException(ErrorCode.COURSE_NOT_FOUND, "과목 정보를 찾을 수 없습니다."));

        List<Qna> qnaList = qnaRepository.findByCourse_Id(courseId);

        return qnaList.stream()
                .map(QnaResponseDto::from)
                .collect(Collectors.toList());
    }

    //------------------- S3 비동기 업로드 헬퍼 ------------------//

    public CompletableFuture<List<String>> uploadFilesToS3(List<MultipartFile> mediaFiles, String s3Id) {
        if(mediaFiles == null || mediaFiles.isEmpty()) {
            return CompletableFuture.completedFuture(new ArrayList<>());
        }

        List<CompletableFuture<String>> uploadFutures = mediaFiles.stream()
                .map(file -> {
                    String fileName = "qna_images/" + s3Id + "/" + System.currentTimeMillis() + "_" + file.getOriginalFilename();
                    try{
                        return s3AsyncService.uploadFile(fileName, file.getBytes(), file.getContentType());
                    } catch (IOException e){
                        return CompletableFuture.<String>failedFuture(new RuntimeException("파일 업로드 실패" + e.getMessage()));
                    }
                })
                .toList();

        return CompletableFuture.allOf(uploadFutures.toArray(new CompletableFuture[0]))
                .thenApply(v -> uploadFutures.stream()
                        .map(CompletableFuture::join)
                        .toList()
                );
    }
}
