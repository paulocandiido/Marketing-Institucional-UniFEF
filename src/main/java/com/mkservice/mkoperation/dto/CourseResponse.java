package com.mkservice.mkoperation.dto;

import java.util.UUID;

public record CourseResponse(UUID id, String name, boolean active) {
}
