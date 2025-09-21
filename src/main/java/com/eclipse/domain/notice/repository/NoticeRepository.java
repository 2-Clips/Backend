package com.eclipse.domain.notice.repository;

import com.eclipse.domain.course.entity.Course;
import com.eclipse.domain.notice.entity.Notice;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface NoticeRepository extends JpaRepository<Notice, Long> {

    List<Notice> findByCourseId(Long courseId);
}
