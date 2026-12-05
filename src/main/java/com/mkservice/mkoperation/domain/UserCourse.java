package com.mkservice.mkoperation.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "user_courses", uniqueConstraints = {
        @UniqueConstraint(name = "uk_user_courses_user_course", columnNames = {"user_id", "course_id"})
})
public class UserCourse {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "course_id", nullable = false)
    private Course course;

    protected UserCourse() {
    }

    public UserCourse(User user, Course course) {
        this.id = UUID.randomUUID();
        this.user = Objects.requireNonNull(user, "user must not be null");
        this.course = Objects.requireNonNull(course, "course must not be null");
        if (user.getRole() != Role.COORDINATION) {
            throw new IllegalArgumentException("Only coordinators can be assigned to courses");
        }
    }

    public UUID getId() { return id; }
    public User getUser() { return user; }
    public Course getCourse() { return course; }
}
