package com.tryna.domain.recommendation.dto;

import com.tryna.domain.action.enums.ItemType;
import com.tryna.domain.event.enums.DateSource;
import com.tryna.domain.event.enums.SourceType;
import com.tryna.domain.recommendation.enums.SuggestionStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Builder;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

public class RecommendationDTO {

    public record RecommendationReqDTO(
            @NotBlank(message = "임시 이벤트 ID는 필수입니다.")
            String tempEventId,
            @NotNull(message = "초안 리비전은 필수입니다.")
            @Min(value = 0, message = "초안 리비전은 0 이상이어야 합니다.")
            Integer draftRevision,
            @NotBlank(message = "이벤트 제목은 필수입니다.")
            String eventTitle,
            @NotNull(message = "소스 유형은 필수입니다.")
            SourceType sourceType,
            @NotNull(message = "시작일 후보는 필수입니다.")
            LocalDate startDateCandidate,
            LocalTime startTimeCandidate,
            LocalDate endDateCandidate,
            LocalTime endTimeCandidate,
            DateSource startDateSource,
            String placeCandidate,
            String description,
            List<String> embeddingWords,
            Boolean isAllDay,
            String originalText,
            @Schema(description = "동일 요청 재전송 시 재사용하는 ID. 요청 내용이 변경되면 새 ID를 사용합니다. 생략 가능.")
            String requestId
    ) {}

    @Builder
    public record RecommendationResDTO(
            String tempEventId,
            Integer draftRevision,
            SuggestionStatus suggestionStatus,
            List<SuggestionItem> suggestions,
            String errorCode,
            List<String> errors,
            String requestId,
            String message,
            List<Warning> warnings
    ) {}

    @Builder
    public record SuggestionItem(
            @Schema(description = "기존 추천 규칙 코드. Brain V3 응답에는 규칙 ID가 없어 null입니다.")
            String sourceCode,
            String displayText,
            ItemType itemType,
            Integer offsetDays,
            LocalDate displayDate,
            String actionType,
            String targetType,
            String defaultTiming,
            Integer selectionRank,
            String parentTempEventId,
            @Schema(description = "Brain V3 추천 실행 내 항목 UUID")
            UUID candidateId,
            String source,
            Activity activity
    ) {}

    public record Warning(String code, String message) {}

    public record Activity(String activityId, String name, String description, String resolution) {}
}
