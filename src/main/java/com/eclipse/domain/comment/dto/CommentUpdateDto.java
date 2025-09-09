package com.eclipse.domain.comment.dto;

import lombok.*;

import java.util.HashSet;
import java.util.Set;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CommentUpdateDto {
    private String content;
    private Set<String> mentions = new HashSet<>();
}
