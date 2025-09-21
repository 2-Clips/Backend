package com.eclipse.domain.video.service;


import com.eclipse.domain.member.entity.Member;
import com.eclipse.domain.member.repository.MemberRepository;
import com.eclipse.domain.s3.S3UploadUtil;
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

import java.util.List;
import java.util.concurrent.CompletableFuture;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class VideoService {

    private final VideoRepository videoRepository;
    private final MemberRepository memberRepository;
    private final S3UploadUtil s3UploadUtil;

    //영상 업로드
    @Transactional
    public CompletableFuture<VideoUploadResponseDto> uploadVideo(VideoUploadRequestDto requestDto, MultipartFile videoFile, Long userId) {

        Member member = memberRepository.findById(userId)
                .orElseThrow(() -> new ApiException(ErrorCode.MEMBER_NOT_FOUND));

        String pathPrefix = "gitpolio-videos/" + requestDto.getTitle();
        String videoUrl = requestDto.getUrl();
        CompletableFuture<String> videoUrlFuture = s3UploadUtil.uploadVideoAsync(videoFile, pathPrefix, videoUrl);

        return videoUrlFuture.thenApply(url -> {
            Video video = requestDto.toEntity(url, member);
            videoRepository.save(video);
            return new VideoUploadResponseDto(video.getId(), video.getTitle(), video.getUrl(), video.getDescription(), video.getWeekNumber(), new VideoUploadResponseDto.ProfessorInfo(member.getId(), member.getName(), member.getProfileImageUrl()));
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

    //수업별 영상 전체 조회
    public List<VideoResponseDto> getVideosByCourse(Long courseId) {
        List<Video> videos = videoRepository.findByCourseId(courseId);
        return videos.stream().map(video -> new VideoResponseDto
                (video.getTitle(), video.getUrl(), video.getDescription(), video.getWeekNumber()))
                .toList();
    }

    //수업과 주차별로 영상 조회
    public List<VideoResponseDto> getVideosByCourseIdAndWeekNumber(Long courseId, int weekNumber) {
        List<Video> videos = videoRepository.findByCourseIdAndWeekNumber(courseId, weekNumber);
        return videos.stream().map(video -> new VideoResponseDto
                (video.getTitle(), video.getUrl(), video.getDescription(), video.getWeekNumber()))
                .toList();
    }

}
