package com.eclipse.domain.video.dto;


import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@AllArgsConstructor
public class VideoResponseDto {
    private String title;
    private String url;
    private String description;
    private Integer weekNumber;
}
