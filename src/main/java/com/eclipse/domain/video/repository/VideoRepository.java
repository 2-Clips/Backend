package com.eclipse.domain.video.repository;

import com.eclipse.domain.video.entity.Video;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface VideoRepository extends JpaRepository<Video, Long> {

    List<Video> findByCourseId(Long courseId);
    List<Video> findByCourseIdAndWeekNumber(Long courseId, int weekNumber);
}
