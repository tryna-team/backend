package com.tryna.infra.brain.dto;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.LocalDate;
import java.time.LocalTime;

public record BrainRecommendationRequestV3(
        String requestId,
        String ownerId,
        String tempEventId,
        int draftRevision,
        String originalText,
        EventInput event
) {
    public record EventInput(
            String title,
            @JsonFormat(shape = JsonFormat.Shape.STRING) LocalDate startDate,
            @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "HH:mm:ss") LocalTime startTime,
            @JsonFormat(shape = JsonFormat.Shape.STRING) LocalDate endDate,
            @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "HH:mm:ss") LocalTime endTime,
            boolean isAllDay,
            String place,
            String description
    ) {}

}
