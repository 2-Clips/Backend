package com.eclipse.domain.shorts.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@AllArgsConstructor
public class ShortsListDto {

    private Long id;
    private String title;
    private String url;
    private String description;
    private Long videoId;
    private ProfessorInfo professor;

    @Getter
    public static class ProfessorInfo {
        private Long id;
        private String name;
        private String profileImageUrl;

        @Builder
        public ProfessorInfo(Long id, String name, String profileImageUrl) {
            this.id = id;
            this.name = name;
            this.profileImageUrl = profileImageUrl;
        }
    }
}
