package com.mkservice.mkoperation.repository;

import com.mkservice.mkoperation.domain.UserCourse;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface UserCourseRepository extends JpaRepository<UserCourse, UUID> {

    List<UserCourse> findByUserId(UUID userId);

    boolean existsByUserIdAndCourseId(UUID userId, UUID courseId);

    void deleteByUserId(UUID userId);
}
