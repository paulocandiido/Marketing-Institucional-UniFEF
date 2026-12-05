package com.mkservice.mkoperation.controller;

import com.mkservice.mkoperation.dto.CourseResponse;
import com.mkservice.mkoperation.dto.CreateCourseRequest;
import com.mkservice.mkoperation.service.AccessService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/courses")
public class CourseController {

    private final AccessService access;

    public CourseController(AccessService access) {
        this.access = access;
    }

    @GetMapping
    public Page<CourseResponse> listCourses(@PageableDefault(size = 20, sort = "name") Pageable pageable) {
        return access.listCourses(pageable);
    }

    @GetMapping("/{courseId}")
    public CourseResponse getCourse(@PathVariable UUID courseId) {
        return access.getCourse(courseId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CourseResponse createCourse(@Valid @RequestBody CreateCourseRequest request) {
        return access.createCourse(request.name());
    }
}
