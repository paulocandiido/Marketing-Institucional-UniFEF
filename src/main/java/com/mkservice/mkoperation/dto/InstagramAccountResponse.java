package com.mkservice.mkoperation.dto;

import com.mkservice.mkoperation.domain.InstagramAccountType;
import java.util.UUID;

public record InstagramAccountResponse(UUID id, InstagramAccountType type, UUID courseId,
        String username, String displayName, boolean active, String connectionStatus, long version) { }
