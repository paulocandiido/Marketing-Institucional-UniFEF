package com.mkservice.mkoperation.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "courses")
public class Course {

    @Id
    private UUID id;

    @Column(nullable = false, length = 150)
    private String name;

    @Column(nullable = false)
    private boolean active;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Version
    @Column(nullable = false)
    private long version;

    protected Course() {
    }

    public Course(String name) {
        this.id = UUID.randomUUID();
        this.createdAt = Instant.now();
        this.active = true;
        rename(name);
    }

    public void rename(String name) {
        String normalized = Objects.requireNonNull(name, "name must not be null").strip();
        if (normalized.isEmpty() || normalized.length() > 150) {
            throw new IllegalArgumentException("name is invalid");
        }
        this.name = normalized;
    }

    public void activate() {
        active = true;
    }

    public void deactivate() {
        active = false;
    }

    public UUID getId() { return id; }
    public String getName() { return name; }
    public boolean isActive() { return active; }
    public Instant getCreatedAt() { return createdAt; }
    public long getVersion() { return version; }
}
