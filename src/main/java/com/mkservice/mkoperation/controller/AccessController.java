package com.mkservice.mkoperation.controller;

import com.mkservice.mkoperation.dto.ChangeUserStatusRequest;
import com.mkservice.mkoperation.dto.CreateUserRequest;
import com.mkservice.mkoperation.dto.ReplaceUserCoursesRequest;
import com.mkservice.mkoperation.dto.UserResponse;
import com.mkservice.mkoperation.dto.UserDirectoryView;
import com.mkservice.mkoperation.service.AccessService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
public class AccessController {

    private final AccessService access;

    public AccessController(AccessService access) {
        this.access = access;
    }

    @GetMapping("/api/me")
    public UserResponse me() {
        return access.me();
    }

    @GetMapping("/api/users")
    public Page<UserResponse> listUsers(@PageableDefault(size = 20, sort = "name") Pageable pageable,
                                       @RequestParam(defaultValue = "TEAM") UserDirectoryView directory) {
        return access.listUsers(pageable, directory);
    }

    @GetMapping("/api/marketing-members")
    public Page<UserResponse> marketingMembers(@PageableDefault(size=20,sort="name")Pageable pageable) {
        return access.marketingMembers(pageable);
    }

    @PostMapping("/api/users")
    @ResponseStatus(HttpStatus.CREATED)
    public UserResponse createUser(@Valid @RequestBody CreateUserRequest request) {
        return access.createUser(request);
    }

    @PatchMapping("/api/users/{userId}/status")
    public UserResponse changeUserStatus(@PathVariable UUID userId,
                                         @Valid @RequestBody ChangeUserStatusRequest request) {
        return access.changeUserStatus(userId, request.active());
    }

    @PutMapping("/api/users/{userId}/courses")
    public UserResponse replaceUserCourses(@PathVariable UUID userId,
                                           @Valid @RequestBody ReplaceUserCoursesRequest request) {
        return access.replaceUserCourses(userId, request.courseIds());
    }

    public record PublishingPermissionsRequest(@jakarta.validation.constraints.NotNull Boolean canPublish,
            Boolean marketingLead) { }

    @PatchMapping("/api/users/{userId}/publishing-permissions")
    public UserResponse publishingPermissions(@PathVariable UUID userId,
            @Valid @RequestBody PublishingPermissionsRequest request) {
        return access.changePublishingPermissions(userId, request.canPublish(), Boolean.TRUE.equals(request.marketingLead()));
    }
}
