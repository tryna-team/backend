package com.tryna.infra.brain.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.tryna.domain.event.dto.EventParseResponse;
import com.tryna.domain.event.enums.DateSource;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

public record BrainRecommendationRequestV3(
        String requestId,
        String ownerId,
        String tempEventId,
        int draftRevision,
        String originalText,
        EventInput event,
        @JsonInclude(JsonInclude.Include.NON_NULL) PreviewSnapshot parsingResult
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

    public record PreviewSnapshot(
            String tempEventId,
            String eventTitle,
            int draftRevision,
            String startDate,
            DateSource dateSource,
            String endDate,
            String startTime,
            String endTime,
            String placeCandidate,
            List<String> toEmbedding,
            boolean isAllDayCandidate,
            boolean needsConfirmation,
            List<EventParseResponse.Warning> warnings
    ) {
        public static PreviewSnapshot from(EventParseResponse preview) {
            if (preview == null) {
                return null;
            }
            return new PreviewSnapshot(
                    preview.tempEventId(), preview.eventTitle(), preview.draftRevision(),
                    preview.startDate(), preview.dateSource(), preview.endDate(), preview.startTime(),
                    preview.endTime(), preview.placeCandidate(),
                    preview.toEmbedding() == null ? List.of() : preview.toEmbedding(),
                    Boolean.TRUE.equals(preview.isAllDayCandidate()),
                    Boolean.TRUE.equals(preview.needsConfirmation()),
                    preview.warnings() == null ? List.of() : preview.warnings()
            );
        }
    }
}
