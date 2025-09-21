package com.eclipse.domain.notice.dto.response;


import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class NoticeUpdateResponseDto {

    private Long id;

    private String title;

    private String content;

    private LocalDateTime uploadTime;

    private String courseName;
}
