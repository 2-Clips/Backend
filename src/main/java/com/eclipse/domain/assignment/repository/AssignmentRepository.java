package com.eclipse.domain.assignment.repository;

import com.eclipse.domain.assignment.entity.Assignment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface AssignmentRepository extends JpaRepository<Assignment, Integer> {

    Optional<Assignment> findById(Long id);
    List<Assignment> findByCourseId(Long courseId);
}
