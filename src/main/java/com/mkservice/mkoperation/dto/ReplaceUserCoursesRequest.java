package com.mkservice.mkoperation.dto;

import jakarta.validation.constraints.NotNull;

import java.util.Set;
import java.util.UUID;

public record ReplaceUserCoursesRequest(@NotNull Set<@NotNull UUID> courseIds) {
}
