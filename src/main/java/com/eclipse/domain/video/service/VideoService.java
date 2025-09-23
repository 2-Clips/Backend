package com.eclipse.domain.video.service;


import com.eclipse.domain.course.entity.Course;
import com.eclipse.domain.course.repository.CourseRepository;
import com.eclipse.domain.member.entity.Member;
import com.eclipse.domain.member.repository.MemberRepository;
import com.eclipse.domain.s3.S3UploadUtil;
import com.eclipse.domain.s3.service.S3AsyncService;
import com.eclipse.domain.video.dto.VideoResponseDto;
import com.eclipse.domain.video.dto.VideoUploadRequestDto;
import com.eclipse.domain.video.dto.VideoUploadResponseDto;
import com.eclipse.domain.video.entity.Video;
import com.eclipse.domain.video.repository.VideoRepository;
import com.eclipse.global.exception.ApiException;
import com.eclipse.global.response.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class VideoService {

    private final VideoRepository videoRepository;
    private final CourseRepository courseRepository;
    private final MemberRepository memberRepository;
    private final S3AsyncService s3AsyncService;

    //영상 업로드
    @Transactional
    public CompletableFuture<VideoUploadResponseDto> uploadVideo(VideoUploadRequestDto requestDto, MultipartFile videoFile, Long userId, Long courseId) {

        Member member = memberRepository.findById(userId)
                .orElseThrow(() -> new ApiException(ErrorCode.MEMBER_NOT_FOUND));

        Course course = courseRepository.findById(courseId)
                .orElseThrow(() -> new ApiException(ErrorCode.COURSE_NOT_FOUND));

        String s3Id = UUID.randomUUID().toString();
        CompletableFuture<List<String>> videoUrlFuture = uploadFileToS3(videoFile, s3Id);

        return videoUrlFuture.thenApply(urls -> {
            String url = urls.isEmpty() ? null : urls.getFirst();
            Video video = requestDto.toEntity(url, member, course);
            videoRepository.save(video);
            return new VideoUploadResponseDto(video.getId(), video.getTitle(), video.getUrl(), video.getDescription(), video.getWeekNumber(), new VideoUploadResponseDto.ProfessorInfo(member.getId(), member.getName(), member.getProfileImageUrl()), video.getCourse().getId());
        });
    }

    //영상 삭제
    @Transactional
    public void deleteVideo(Long videoId, Long userId) {
        Video video = videoRepository.findById(videoId)
                .orElseThrow(() -> new ApiException(ErrorCode.VIDEO_NOT_FOUND));

        //본인이 올린 영상이 아니라면 삭제 불가능
        if (!video.getProfessor().getId().equals(userId)) {
            throw new ApiException(ErrorCode.FORBIDDEN);
        }
        videoRepository.delete(video);
    }

    public VideoResponseDto getVideoById(Long videoId) {
        Video video = videoRepository.findById(videoId)
                .orElseThrow(() -> new ApiException(ErrorCode.VIDEO_NOT_FOUND));
        return new VideoResponseDto(video.getId(), video.getTitle(), video.getUrl(), video.getDescription(), video.getWeekNumber(), new VideoResponseDto.ProfessorInfo(video.getProfessor().getId(), video.getProfessor().getName(), video.getProfessor().getProfileImageUrl()), video.getCourse().getId());
    }

    //수업별 영상 전체 조회
    public List<VideoResponseDto> getVideosByCourse(Long courseId) {
        List<Video> videos = videoRepository.findByCourseId(courseId);
        return videos.stream().map(video -> new VideoResponseDto
                (video.getId(), video.getTitle(), video.getUrl(), video.getDescription(), video.getWeekNumber(), new VideoResponseDto.ProfessorInfo(video.getProfessor().getId(), video.getProfessor().getName(), video.getProfessor().getProfileImageUrl()), video.getCourse().getId()))
                .toList();
    }

    //수업과 주차별로 영상 조회
    public List<VideoResponseDto> getVideosByCourseIdAndWeekNumber(Long courseId, int weekNumber) {
        List<Video> videos = videoRepository.findByCourseIdAndWeekNumber(courseId, weekNumber);
        return videos.stream().map(video -> new VideoResponseDto
                (video.getId(), video.getTitle(), video.getUrl(), video.getDescription(), video.getWeekNumber(), new VideoResponseDto.ProfessorInfo(video.getProfessor().getId(), video.getProfessor().getName(), video.getProfessor().getProfileImageUrl()), video.getCourse().getId()))
                .toList();
    }

    public CompletableFuture<List<String>> uploadFilesToS3(List<MultipartFile> mediaFiles, String s3Id) {
        if(mediaFiles == null || mediaFiles.isEmpty()) {
            return CompletableFuture.completedFuture(new ArrayList<>());
        }

        List<CompletableFuture<String>> uploadFutures = mediaFiles.stream()
                .map(file -> {
                    String fileName = "lecture_videos/" + s3Id + "/" + System.currentTimeMillis() + "_" + file.getOriginalFilename();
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

    public CompletableFuture<List<String>> uploadFileToS3(MultipartFile mediaFile, String s3Id) {
        if (mediaFile == null || mediaFile.isEmpty()) {
            return CompletableFuture.completedFuture(new ArrayList<>());
        }

        String fileName = "lecture_videos/" + s3Id + "/" + System.currentTimeMillis() + "_" + mediaFile.getOriginalFilename();
        try {
            CompletableFuture<String> uploadFuture = s3AsyncService.uploadFile(fileName, mediaFile.getBytes(), mediaFile.getContentType());
            return uploadFuture.thenApply(url -> {
                List<String> urls = new ArrayList<>();
                urls.add(url);
                return urls;
            });
        } catch (IOException e) {
            CompletableFuture<List<String>> failedFuture = new CompletableFuture<>();
            failedFuture.completeExceptionally(new RuntimeException("파일 업로드 실패: " + e.getMessage()));
            return failedFuture;
        }
    }

}
