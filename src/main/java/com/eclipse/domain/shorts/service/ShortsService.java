package com.eclipse.domain.shorts.service;


import com.eclipse.domain.course.entity.Course;
import com.eclipse.domain.member.entity.Member;
import com.eclipse.domain.member.repository.MemberRepository;
import com.eclipse.domain.s3.service.S3AsyncService;
import com.eclipse.domain.shorts.dto.ShortsListDto;
import com.eclipse.domain.shorts.dto.ShortsRequestDto;
import com.eclipse.domain.shorts.dto.ShortsResponseDto;
import com.eclipse.domain.shorts.entity.Shorts;
import com.eclipse.domain.shorts.repository.ShortsRepository;
import com.eclipse.domain.video.dto.VideoUploadRequestDto;
import com.eclipse.domain.video.dto.VideoUploadResponseDto;
import com.eclipse.domain.video.entity.Video;
import com.eclipse.domain.video.repository.VideoRepository;
import com.eclipse.global.exception.ApiException;
import com.eclipse.global.response.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static java.util.stream.Collectors.toList;

@Service
@Slf4j
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ShortsService {

    private final ShortsRepository shortsRepository;
    private final MemberRepository memberRepository;
    private final VideoRepository videoRepository;
    private final RestTemplate restTemplate;
    private final S3AsyncService s3AsyncService;

    @Transactional // 시연용 쇼츠 영상 생성 (제목, 설명 모두 포함하여 업로드)
    public CompletableFuture<ShortsListDto> createDemoShorts(Long userId, MultipartFile shortsFile, ShortsRequestDto requestDto, Long videoId) {
        final long startAt = System.currentTimeMillis();

        log.info("[createDemoShorts] userId={}, videoId={}, fileName={}, size={} bytes, contentType={}, requestDtoNull={}",
                userId,
                videoId,
                shortsFile != null ? shortsFile.getOriginalFilename() : "null",
                shortsFile != null ? shortsFile.getSize() : -1,
                shortsFile != null ? shortsFile.getContentType() : "null",
                requestDto == null
        );

        Member member = memberRepository.findById(userId)
                .orElseThrow(() -> {
                    log.warn("[createDemoShorts] MEMBER_NOT_FOUND userId={}", userId);
                    return new ApiException(ErrorCode.MEMBER_NOT_FOUND);
                });

        Video video = videoRepository.findById(videoId)
                .orElseThrow(() -> {
                    log.warn("[createDemoShorts] VIDEO_NOT_FOUND videoId={}", videoId);
                    return new ApiException(ErrorCode.VIDEO_NOT_FOUND);
                });

        String s3Id = UUID.randomUUID().toString();
        log.info("[createDemoShorts] generated s3Id={}, start S3 upload", s3Id);

        CompletableFuture<List<String>> videoUrlFuture = uploadFileToS3(shortsFile, s3Id);

        return videoUrlFuture.handle((urls, ex) -> {
            if (ex != null) {
                log.error("[createDemoShorts] S3 upload failed s3Id={}, cause={}", s3Id, ex.toString(), ex);
                throw new RuntimeException(ex);
            }

            String url = (urls == null || urls.isEmpty()) ? null : urls.get(0);
            log.info("[createDemoShorts] S3 upload success s3Id={}, urlPresent={}, url={}",
                    s3Id, url != null, url);

            try {
                Shorts shorts = requestDto.toEntity(url, s3Id, member, video);
                shortsRepository.save(shorts);

                ShortsListDto dto = new ShortsListDto(
                        shorts.getId(),
                        shorts.getTitle(),
                        shorts.getUrl(),
                        shorts.getDescription(),
                        shorts.getVideo().getId(),
                        new ShortsListDto.ProfessorInfo(
                                shorts.getMember().getId(),
                                shorts.getMember().getName(),
                                shorts.getMember().getProfileImageUrl()
                        )
                );

                long took = System.currentTimeMillis() - startAt;
                log.info("[createDemoShorts] saved shorts id={}, took={} ms", shorts.getId(), took);
                return dto;
            } catch (Exception e) {
                log.error("[createDemoShorts] persist/convert failed s3Id={}, urlPresent={}, cause={}",
                        s3Id, url != null, e.toString(), e);
                throw e instanceof RuntimeException ? (RuntimeException) e : new RuntimeException(e);
            }
        });
    }

    @Transactional
    public List<ShortsResponseDto> createShorts(Long userId, Long videoId) {

        Member member = memberRepository.findById(userId)
                .orElseThrow(() -> new ApiException(ErrorCode.MEMBER_NOT_FOUND));

        Video video = videoRepository.findById(videoId)
                .orElseThrow(() -> new ApiException(ErrorCode.VIDEO_NOT_FOUND));

        String videoUrl = video.getUrl();
        String url = "http://localhost:6000/process";
        ShortsResponseDto[] responseArray = restTemplate.postForObject(url, videoUrl, ShortsResponseDto[].class);
        if (responseArray == null || responseArray.length == 0) {
            throw new ApiException(ErrorCode.SHORTS_CREATION_FAILED);
        }
        List<ShortsResponseDto> responseList = List.of(responseArray);

        // 쇼츠 엔티티 생성 및 저장
        for (ShortsResponseDto shortsResponseDto : responseList) {
            Shorts shorts = Shorts.builder()
                    .title(shortsResponseDto.getStored_filename())
                    .url(shortsResponseDto.getClip_s3_url())
                    .member(member)
                    .video(video)
                    .build();
            shortsRepository.save(shorts);
        }

        return responseList;
    }

    @Transactional
    public ShortsListDto postShorts(ShortsRequestDto requestDto, Long userId, Long shortsId) {
        Shorts shorts = shortsRepository.findById(shortsId)
                .orElseThrow(() -> new ApiException(ErrorCode.SHORTS_NOT_FOUND));

        if (!shorts.getMember().getId().equals(userId)) {
            throw new ApiException(ErrorCode.UNAUTHORIZED);
        }

        shorts.setTitle(requestDto.getTitle());
        shorts.setDescription(requestDto.getDescription());

        return new ShortsListDto(
                shorts.getId(),
                shorts.getTitle(),
                shorts.getUrl(),
                shorts.getDescription(),
                shorts.getVideo().getId(),
                new ShortsListDto.ProfessorInfo(
                        shorts.getMember().getId(),
                        shorts.getMember().getName(),
                        shorts.getMember().getProfileImageUrl()
                )
        );
    }

    @Transactional
    public void deleteShorts(Long shortsId, Long userId) {
        Shorts shorts = shortsRepository.findById(shortsId)
                .orElseThrow(() -> new ApiException(ErrorCode.SHORTS_NOT_FOUND));

        if (!shorts.getMember().getId().equals(userId)) {
            throw new ApiException(ErrorCode.UNAUTHORIZED);
        }

        shortsRepository.delete(shorts);
    }

    public List<ShortsListDto> getShortsByVideo(Long videoId) {
        List<Shorts> shortsList = shortsRepository.findByVideoId(videoId);
        return shortsList.stream()
                .map(shorts -> new ShortsListDto(
                        shorts.getId(),
                        shorts.getTitle(),
                        shorts.getUrl(),
                        shorts.getDescription(),
                        shorts.getVideo().getId(),
                        new ShortsListDto.ProfessorInfo(
                                shorts.getMember().getId(),
                                shorts.getMember().getName(),
                                shorts.getMember().getProfileImageUrl()
                        )
                ))
                .toList();
    }

    public ShortsListDto getShortsById(Long shortsId) {
        Shorts shorts = shortsRepository.findById(shortsId)
                .orElseThrow(() -> new ApiException(ErrorCode.SHORTS_NOT_FOUND));
        return new ShortsListDto(
                shorts.getId(),
                shorts.getTitle(),
                shorts.getUrl(),
                shorts.getDescription(),
                shorts.getVideo().getId(),
                new ShortsListDto.ProfessorInfo(
                        shorts.getMember().getId(),
                        shorts.getMember().getName(),
                        shorts.getMember().getProfileImageUrl()
                )
        );
    }



    public CompletableFuture<List<String>> uploadFileToS3(MultipartFile mediaFile, String s3Id) {
        if (mediaFile == null || mediaFile.isEmpty()) {
            return CompletableFuture.completedFuture(new ArrayList<>());
        }

        String fileName = "shorts/" + s3Id + "/" + System.currentTimeMillis() + "_" + mediaFile.getOriginalFilename();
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

    public List<ShortsListDto> getAllShorts(Long userId) {
        Member member = memberRepository.findById(userId)
                .orElseThrow(() -> new ApiException(ErrorCode.MEMBER_NOT_FOUND));

        List<Shorts> shortsList = shortsRepository.findAll();
        return shortsList.stream()
                .map(shorts -> new ShortsListDto(
                        shorts.getId(),
                        shorts.getTitle(),
                        shorts.getUrl(),
                        shorts.getDescription(),
                        shorts.getVideo().getId(),
                        new ShortsListDto.ProfessorInfo(
                                shorts.getMember().getId(),
                                shorts.getMember().getName(),
                                shorts.getMember().getProfileImageUrl()
                        )
                ))
                .collect(toList());
    }
}
