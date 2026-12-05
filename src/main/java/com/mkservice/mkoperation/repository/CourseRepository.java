package com.mkservice.mkoperation.repository;

import com.mkservice.mkoperation.domain.Course;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface CourseRepository extends JpaRepository<Course, UUID> {

    List<Course> findByActiveTrueOrderByNameAsc();
}
