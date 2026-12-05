package com.mkservice.mkoperation.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Immutable
@Table(name = "audit_logs")
public class AuditLog {

    @Id
    private UUID id;

    @Column(name = "actor_id", updatable = false)
    private UUID actorId;

    @Column(nullable = false, length = 80, updatable = false)
    private String action;

    @Column(name = "resource_type", nullable = false, length = 80, updatable = false)
    private String resourceType;

    @Column(name = "resource_id", nullable = false, updatable = false)
    private UUID resourceId;

    @Column(nullable = false, length = 1000, updatable = false)
    private String details;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected AuditLog() {
    }

    public AuditLog(UUID actorId, String action, String resourceType, UUID resourceId, String details) {
        this.id = UUID.randomUUID();
        this.actorId = actorId;
        this.action = requiredText(action, "action", 80);
        this.resourceType = requiredText(resourceType, "resourceType", 80);
        this.resourceId = Objects.requireNonNull(resourceId, "resourceId must not be null");
        this.details = requiredText(details, "details", 1000);
        this.createdAt = Instant.now();
    }

    private static String requiredText(String value, String field, int maximumLength) {
        String normalized = Objects.requireNonNull(value, field + " must not be null").strip();
        if (normalized.isEmpty() || normalized.length() > maximumLength) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

    public UUID getId() { return id; }
    public UUID getActorId() { return actorId; }
    public String getAction() { return action; }
    public String getResourceType() { return resourceType; }
    public UUID getResourceId() { return resourceId; }
    public String getDetails() { return details; }
    public Instant getCreatedAt() { return createdAt; }
}
