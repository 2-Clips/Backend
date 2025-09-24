package com.eclipse.domain.shorts.dto;


import lombok.*;

import java.time.Instant;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
public class ShortsResponseDto {

    private Long id;
    private String job_id;
    private String mode;
    private String source_url;
    private String stored_filename;
    private String output_count;
    private String clip_index;
    private String clip_filename;
    private Integer clip_size_bytes;
    private String clip_s3_url;
    private Instant started_at;
    private Instant completed_at;
    private Float duration_seconds;
}
