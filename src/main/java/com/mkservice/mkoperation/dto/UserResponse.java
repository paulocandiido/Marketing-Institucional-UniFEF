package com.mkservice.mkoperation.dto;

import com.mkservice.mkoperation.domain.Role;

import java.util.Set;
import java.util.UUID;

// marketingLead is retained as false for older local clients; it grants no authority.
public record UserResponse(UUID id, String name, String username, String email,
                           Role role, boolean active, boolean canPublish, boolean marketingLead, Set<UUID> courseIds,
                           boolean activationPending) {

    public UserResponse {
        courseIds = Set.copyOf(courseIds);
    }
}
