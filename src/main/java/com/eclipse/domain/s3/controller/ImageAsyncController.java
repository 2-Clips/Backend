package com.eclipse.domain.s3.controller;

import com.eclipse.domain.s3.dto.S3ResponseDto;
import com.eclipse.domain.s3.service.S3AsyncService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CompletableFuture;

@RestController
@RequestMapping("/api/async/images")
@RequiredArgsConstructor
public class ImageAsyncController {

    private final S3AsyncService s3AsyncService;

    /**
     * 비동기적으로 이미지 업로드
     */

    @PostMapping("/upload")
    public CompletableFuture<ResponseEntity<S3ResponseDto>> uploadImage(@RequestParam("file") MultipartFile file) {
        try {
            String contentType = file.getContentType();
            byte[] fileBytes = file.getBytes();
            String fileName = System.currentTimeMillis() + "_" + file.getOriginalFilename();

            return s3AsyncService.uploadFile(fileName, fileBytes, contentType)
                    .thenApply(url -> ResponseEntity.ok(
                            S3ResponseDto.builder()
                                    .message("File uploaded successfully")
                                    .url(url)
                                    .fileName(fileName)
                                    .build()
                    ));
        } catch (IOException e) {
            return CompletableFuture.completedFuture(ResponseEntity.badRequest().body(
                    S3ResponseDto.builder()
                            .message("File upload failed")
                            .error(e.getMessage())
                            .build()
            ));
        }
    }

    /**
     * 비동기적으로 이미지 삭제
     */
    @DeleteMapping("/delete")
    public CompletableFuture<ResponseEntity<S3ResponseDto>> deleteImage(@RequestParam("fileName") String fileName) {
        // 이 API로 업로드한 루트 파일만 처리한다. 게시글 등 관리 경로의 삭제는 소유 서비스가 맡는다.
        if (fileName.isBlank() || fileName.contains("/") || fileName.contains("\\")) {
            return CompletableFuture.completedFuture(ResponseEntity.status(403).body(
                    S3ResponseDto.builder().message("관리되는 파일은 해당 리소스 API에서 삭제해야 합니다.")
                            .fileName(fileName).build()));
        }
        return s3AsyncService.deleteFiles(List.of(fileName))
                .thenApply(voidRes -> ResponseEntity.ok(
                        S3ResponseDto.builder()
                                .message("File deleted successfully")
                                .fileName(fileName)
                                .build()
                ))
                .exceptionally(ex -> ResponseEntity.badRequest().body(
                        S3ResponseDto.builder()
                                .message("File deletion failed")
                                .fileName(fileName)
                                .error(ex.getMessage())
                                .build()
                ));
    }
}
