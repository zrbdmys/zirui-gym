package com.opengym.repository;

import com.opengym.entity.Routine;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface RoutineRepository extends JpaRepository<Routine, Long> {
    List<Routine> findByUserIdOrderBySortOrderAscIdAsc(Long userId);
}
