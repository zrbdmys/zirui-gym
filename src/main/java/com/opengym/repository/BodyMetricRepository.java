package com.opengym.repository;

import com.opengym.entity.BodyMetric;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface BodyMetricRepository extends JpaRepository<BodyMetric, Long> {
    List<BodyMetric> findByUserIdOrderByRecordedDateDesc(Long userId);
    List<BodyMetric> findByUserIdOrderByRecordedDateAsc(Long userId);
}
