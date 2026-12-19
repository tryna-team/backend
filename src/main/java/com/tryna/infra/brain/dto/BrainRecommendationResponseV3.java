package com.tryna.infra.brain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

@JsonIgnoreProperties(ignoreUnknown = true)
public record BrainRecommendationResponseV3(
        String contractVersion,
        String harnessVersion,
        String requestId,
        String tempEventId,
        String eventId,
        Integer draftRevision,
        Status status,
        String message,
        List<Item> items,
        List<Issue> warnings,
        Issue error,
        Processing processing
) {
    public enum Status { READY, EMPTY, PARTIAL, ERROR }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Item(UUID id, String title, LocalDate dueDate, LocalTime dueTime, Source source, Activity activity) {}

    public enum Source { NEO4J, LLM, UNKNOWN }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Activity(String activityId, String name, String description, Resolution resolution) {}

    public enum Resolution { EXISTING, NEW }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Issue(String code, String message) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Processing(long durationMs, long llmDurationMs, int llmAttemptCount) {}
}
