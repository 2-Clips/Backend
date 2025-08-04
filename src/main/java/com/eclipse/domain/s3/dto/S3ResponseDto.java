package com.eclipse.domain.s3.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Builder
@AllArgsConstructor
public class S3ResponseDto {
    private String message;
    private String url;
    private String fileName;
    private String error;
}
