package com.mkservice.mkoperation.dto;

import com.mkservice.mkoperation.domain.InstagramAccountType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record CreateInstagramAccountRequest(
        @NotNull InstagramAccountType type,
        UUID courseId,
        @NotBlank @Pattern(regexp = "[a-zA-Z0-9._]{1,100}") String username,
        @NotBlank @Size(max = 150) String displayName) { }
