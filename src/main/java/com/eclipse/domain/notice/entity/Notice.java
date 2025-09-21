package com.eclipse.domain.notice.entity;

import com.eclipse.domain.course.entity.Course;
import com.eclipse.global.entity.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Getter
@Setter
public class Notice extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String title;

    private String content;

    private LocalDateTime uploadTime;

    @ManyToOne(fetch = FetchType.LAZY)
    private Course course;
}
