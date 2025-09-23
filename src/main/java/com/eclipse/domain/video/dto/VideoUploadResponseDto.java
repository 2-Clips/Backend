package com.eclipse.domain.video.dto;

import com.eclipse.domain.member.entity.Member;
import com.eclipse.domain.video.entity.Video;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@AllArgsConstructor
public class VideoUploadResponseDto {

    private Long id;
    private String title;
    private String url;
    private String description;
    private Integer weekNumber;
    private ProfessorInfo professor;
    private Long courseId;

    @Getter
    public static class ProfessorInfo {
        private Long id;
        private String name;
        private String email;

        @Builder
        public ProfessorInfo(Long id, String name, String email) {
            this.id = id;
            this.name = name;
            this.email = email;
        }
    }
}
