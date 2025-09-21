package com.eclipse.domain.comment.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.*;

import java.util.Set;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CommentCreateDto {
    private Long postId;
    private Long qnaId;
    private Long parentId;
    @NotBlank(message = "댓글 내용은 필수입니다.")
    private String content;
    @Builder.Default
    private Set<String> mentions = Set.of();
}
