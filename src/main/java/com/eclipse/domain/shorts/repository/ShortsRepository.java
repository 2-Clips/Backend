package com.eclipse.domain.shorts.repository;


import com.eclipse.domain.shorts.entity.Shorts;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Repository
public interface ShortsRepository extends JpaRepository<Shorts, Long> {

    List<Shorts> findByVideoId(Long videoId);
}
