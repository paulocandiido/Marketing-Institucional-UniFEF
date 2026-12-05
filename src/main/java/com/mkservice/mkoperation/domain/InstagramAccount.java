package com.mkservice.mkoperation.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "instagram_accounts")
public class InstagramAccount {
    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "account_type", nullable = false, length = 30, updatable = false)
    private InstagramAccountType type;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "course_id", updatable = false)
    private Course course;

    @Column(nullable = false, unique = true, length = 100)
    private String username;

    @Column(name = "display_name", nullable = false, length = 150)
    private String displayName;

    @Column(nullable = false)
    private boolean active;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "registered_by", nullable = false, updatable = false)
    private User registeredBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Version
    @Column(nullable = false)
    private long version;

    protected InstagramAccount() { }

    public InstagramAccount(InstagramAccountType type, Course course, String username,
            String displayName, User registeredBy) {
        this.type = Objects.requireNonNull(type, "type must not be null");
        if ((type == InstagramAccountType.COURSE) != (course != null)) {
            throw new IllegalArgumentException("Course accounts require a course; institutional accounts cannot have one");
        }
        this.id = UUID.randomUUID();
        this.course = course;
        this.registeredBy = Objects.requireNonNull(registeredBy, "registeredBy must not be null");
        this.createdAt = Instant.now();
        this.active = true;
        updateMetadata(username, displayName);
    }

    public boolean updateMetadata(String username, String displayName) {
        String normalizedUsername = Objects.requireNonNull(username, "username must not be null")
                .strip().toLowerCase(Locale.ROOT);
        String normalizedName = Objects.requireNonNull(displayName, "displayName must not be null").strip();
        // Internal registry limits; this does not validate an account with Meta.
        if (!normalizedUsername.matches("[a-z0-9._]{1,100}")
                || normalizedName.isEmpty() || normalizedName.length() > 150) {
            throw new IllegalArgumentException("Invalid account metadata");
        }
        boolean changed = !normalizedUsername.equals(this.username) || !normalizedName.equals(this.displayName);
        this.username = normalizedUsername;
        this.displayName = normalizedName;
        return changed;
    }

    public boolean setActive(boolean active) {
        boolean changed = this.active != active;
        this.active = active;
        return changed;
    }

    public UUID getId() { return id; }
    public InstagramAccountType getType() { return type; }
    public Course getCourse() { return course; }
    public String getUsername() { return username; }
    public String getDisplayName() { return displayName; }
    public boolean isActive() { return active; }
    public Instant getCreatedAt() { return createdAt; }
    public long getVersion() { return version; }
}
