package com.eclipse.domain.course.entity;


import com.eclipse.domain.assignment.entity.Assignment;
import com.eclipse.domain.member.entity.Member;
import com.eclipse.domain.notice.entity.Notice;
import com.eclipse.domain.qna.entity.Qna;
import com.eclipse.domain.quiz.entity.Quiz;
import com.eclipse.domain.video.dto.VideoUploadResponseDto;
import com.eclipse.global.entity.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.util.List;

@Getter
@Setter
@Entity
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PROTECTED)
@Builder
public class Course extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String name;

    private String description;

    //과목의 질문들
    @OneToMany(mappedBy = "course", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<Qna> qnaList;

    //과목의 퀴즈들
    @OneToMany(mappedBy = "course", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<Quiz> quizzes;

    //과목의 공지들
    @OneToMany(mappedBy = "course", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<Notice> notices;

    //과목의 과제들
    @OneToMany(mappedBy = "course", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<Assignment> assignments;

    //등록한 유저(교수)
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id")
    private Member professor;
}
