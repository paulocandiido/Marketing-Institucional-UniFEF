package com.mkservice.mkoperation.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public final class PublicationDtos {
    private PublicationDtos() { }
    public record TargetInput(@NotNull UUID accountId, @Size(max=5000) String caption, boolean requestApproval) { }
    public record SaveRequest(@NotBlank @Size(max=150) String title,
            @NotNull @Pattern(regexp="POST|CAROUSEL|STORY|REEL") String format,
            @NotNull @Size(max=5000) String caption, UUID sourceCourseId, Long revision,
            @NotEmpty @Size(max=200) List<@Valid TargetInput> destinations,
            @Size(max=10) List<String> mediaOrder) { }
    public record DecisionRequest(@NotNull @Positive Long revision, boolean approve, @Size(max=1000) String reason) { }
    public record ConfirmRequest(@NotNull @Positive Long revision, @NotBlank String confirmation,
            Instant scheduledAt, boolean retryFailures, boolean acknowledgeDuplicates,
            Set<UUID> failAccounts, Set<UUID> unknownAccounts, @Pattern(regexp="SIMULATION|REAL") String mode) {
        public ConfirmRequest {
            mode = mode == null || mode.isBlank() ? "SIMULATION" : mode;
        }
        public ConfirmRequest(Long revision, String confirmation, Instant scheduledAt, boolean retryFailures,
                boolean acknowledgeDuplicates, Set<UUID> failAccounts, Set<UUID> unknownAccounts) {
            this(revision, confirmation, scheduledAt, retryFailures, acknowledgeDuplicates, failAccounts, unknownAccounts, "SIMULATION");
        }
    }
    public record RevisionRequest(@NotNull @Positive Long revision) { }
    public record MediaView(UUID id, String url, int position, String contentType) { }
    public record TargetView(UUID id, String username, String displayName, String type, UUID courseId) { }
    public record DestinationView(UUID id, UUID accountId, String username, String displayName, String type,
            UUID courseId, String caption, String requiredApprover, String approval, String approvalReason,
            String status, Instant scheduledAt, String problem, Instant lastAttemptAt, UUID simulationId,
            boolean canApprove, boolean duplicate, String executionMode, String metaMediaId, String permalink, Instant publishedAt,
            String publisherName, Instant completedAt) { }
    public record Detail(UUID id, String title, String format, String caption, UUID creatorId,
            String creatorName, String originRole, UUID sourceCourseId, long revision, Instant createdAt,
            List<MediaView> media, List<DestinationView> destinations, boolean canEdit, boolean canSubmit, boolean canPublish,
            boolean canSuspend, boolean simulationEnabled, boolean realPublishingEnabled,
            boolean realStoryEnabled,boolean realCarouselEnabled,boolean realSchedulingEnabled,boolean realReelEnabled) { }
    public record PublicationPage(List<Detail> content, int page, int size, boolean hasNext) { }
}
