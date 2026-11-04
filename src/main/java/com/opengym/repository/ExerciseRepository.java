package com.opengym.repository;

import com.opengym.entity.Exercise;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ExerciseRepository extends JpaRepository<Exercise, String> {
    List<Exercise> findByPrimaryMuscleOrderByIdAsc(String primaryMuscle);
    List<Exercise> findByEquipmentOrderByIdAsc(String equipment);
}
