package com.tryna.domain.recommendation.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tryna.domain.action.enums.ItemType;
import com.tryna.domain.event.repository.EventPreviewRedisRepository;
import com.tryna.domain.recommendation.dto.RecommendationDTO;
import com.tryna.domain.recommendation.enums.SuggestionStatus;
import com.tryna.domain.recommendation.repository.RecommendationRevisionRedisRepository;
import com.tryna.global.exception.BusinessException;
import com.tryna.global.exception.RecommendationErrorCode;
import com.tryna.infra.brain.BrainClient;
import com.tryna.infra.brain.dto.BrainErrorResponse;
import com.tryna.infra.brain.dto.BrainRecommendationRequestV3;
import com.tryna.infra.brain.dto.BrainRecommendationResponseV3;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;


@Service
@Slf4j
@RequiredArgsConstructor
public class RecommendationService {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final String RECOMMENDATION_PATH =
            "/api/v3/recommendations";
    private static final String ERROR_RESPONSE_BODY_MISSING =
            "D100_BRAIN_RESPONSE_BODY_MISSING";
    private static final String ERROR_RESPONSE_MISMATCH =
            "D100_BRAIN_RESPONSE_MISMATCH";
    private static final String ERROR_CLIENT =
            "D100_BRAIN_CLIENT_ERROR";
    private static final String ERROR_AUTH =
            "D100_BRAIN_AUTH_FAILED";
    private static final String ERROR_REQUEST_INVALID =
            "D100_BRAIN_REQUEST_INVALID";
    private static final String ERROR_SERVER =
            "D100_BRAIN_SERVER_ERROR";
    private static final String ERROR_CONNECTION =
            "D100_BRAIN_CONNECTION_FAILED";
    private static final String ERROR_INVALID_RESPONSE =
            "D100_BRAIN_INVALID_RESPONSE";

    private final BrainClient brainClient;
    private final RecommendationRevisionRedisRepository revisionRepository;
    private final EventPreviewRedisRepository previewRepository;

    public RecommendationDTO.RecommendationResDTO recommend(
            long userId,
            RecommendationDTO.RecommendationReqDTO request
    ) {

        if (!registerLatestRevision(userId, request)) {
            throw new BusinessException(
                    RecommendationErrorCode.STALE_DRAFT_REVISION_409
            );
        }

        BrainRecommendationRequestV3 brainRequest = buildBrainRequest(userId, request);
        String requestId = brainRequest.requestId();
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);

            ResponseEntity<BrainRecommendationResponseV3> response =
                    brainClient.exchangeRecommendation(
                            RECOMMENDATION_PATH,
                            HttpMethod.POST,
                            new HttpEntity<>(brainRequest, headers),
                            BrainRecommendationResponseV3.class
                    );

            validateLatestRevision(userId, request);
            BrainRecommendationResponseV3 body = response.getBody();

            if (body == null) {
                return fallbackResponse(
                        request,
                        requestId,
                        ERROR_RESPONSE_BODY_MISSING,
                        "추천 서버 응답 본문이 없습니다."
                );
            }

            if (!requestId.equals(body.requestId())
                    || !Objects.equals(request.tempEventId(), body.tempEventId())
                    || body.eventId() != null
                    || !Objects.equals(request.draftRevision(), body.draftRevision())
            ) {
                log.warn(
                        "Brain recommendation request-response mismatch. " +
                                "requestedTempEventId={}, respondedTempEventId={}, " +
                                "requestedRevision={}, respondedRevision={}, requestedId={}, respondedId={}",
                        request.tempEventId(),
                        body.tempEventId(),
                        request.draftRevision(),
                        body.draftRevision(),
                        brainRequest.requestId(),
                        body.requestId()
                );

                return fallbackResponse(
                        request,
                        requestId,
                        ERROR_RESPONSE_MISMATCH,
                        "추천 요청과 응답 정보가 일치하지 않습니다."
                );
            }

            return mapResponse(request, body);
        } catch (HttpClientErrorException.Conflict e) {
            if (isStaleRevisionResponse(e)) {
                log.info(
                        "Stale Brain recommendation response discarded. " +
                                "tempEventId={}, draftRevision={}",
                        request.tempEventId(),
                        request.draftRevision()
                );

                throw new BusinessException(
                        RecommendationErrorCode.STALE_DRAFT_REVISION_409
                );
            }

            return fallbackResponse(
                    request,
                    requestId,
                    ERROR_CLIENT,
                    "추천 항목을 불러오지 못했습니다."
            );
        } catch (HttpClientErrorException e) {
            log.error(
                    "Brain recommendation client error. " +
                            "status={}, tempEventId={}, draftRevision={}, path={}",
                    e.getStatusCode(),
                    request.tempEventId(),
                    request.draftRevision(),
                    RECOMMENDATION_PATH
            );

            String errorCode = switch (e.getStatusCode().value()) {
                case 401 -> ERROR_AUTH;
                case 422 -> ERROR_REQUEST_INVALID;
                default -> ERROR_CLIENT;
            };
            return fallbackResponse(
                    request,
                    requestId,
                    errorCode,
                    "추천 항목을 불러오지 못했습니다."
            );

        } catch (HttpServerErrorException e) {
            log.error(
                    "Brain recommendation server error. " +
                            "status={}, tempEventId={}, draftRevision={}, path={}",
                    e.getStatusCode(),
                    request.tempEventId(),
                    request.draftRevision(),
                    RECOMMENDATION_PATH
            );

            return fallbackResponse(
                    request,
                    requestId,
                    ERROR_SERVER,
                    "추천 항목을 불러오지 못했습니다."
            );

        } catch (ResourceAccessException e) {
            log.warn(
                    "Brain recommendation connection failed. " +
                            "tempEventId={}, draftRevision={}, path={}",
                    request.tempEventId(),
                    request.draftRevision(),
                    RECOMMENDATION_PATH,
                    e
            );

            return fallbackResponse(
                    request,
                    requestId,
                    ERROR_CONNECTION,
                    "추천 서버에 연결하지 못했습니다."
            );

        } catch (RestClientException e) {
            log.error(
                    "Brain recommendation response handling failed. " +
                            "tempEventId={}, draftRevision={}, path={}",
                    request.tempEventId(),
                    request.draftRevision(),
                    RECOMMENDATION_PATH,
                    e
            );

            return fallbackResponse(
                    request,
                    requestId,
                    ERROR_INVALID_RESPONSE,
                    "추천 서버 응답을 처리하지 못했습니다."
            );
        }
    }

    private boolean isStaleRevisionResponse(
            HttpClientErrorException.Conflict exception
    ) {
        try {
            BrainErrorResponse errorResponse = OBJECT_MAPPER.readValue(
                    exception.getResponseBodyAsByteArray(),
                    BrainErrorResponse.class
            );

            return errorResponse != null && RecommendationErrorCode.STALE_DRAFT_REVISION_409
                    .getCode()
                    .equals(errorResponse.code());
        } catch (IOException e) {
            log.warn(
                    "Failed to parse Brain conflict response. status={}",
                    exception.getStatusCode(),
                    e
            );
            return false;
        }
    }

    private BrainRecommendationRequestV3 buildBrainRequest(long userId, RecommendationDTO.RecommendationReqDTO request) {
        EventPreviewRedisRepository.Snapshot snapshot = previewRepository.find(
                userId, request.tempEventId(), request.draftRevision()
        );
        String originalText = request.originalText();
        if (snapshot != null && StringUtils.hasText(originalText)
                && !Objects.equals(originalText, snapshot.originalText())) {
            snapshot = null;
        }
        if (!StringUtils.hasText(originalText) && snapshot != null) {
            originalText = snapshot.originalText();
        }
        boolean isAllDay = request.isAllDay() != null ? request.isAllDay()
                : request.startTimeCandidate() == null && request.endTimeCandidate() == null;
        BrainRecommendationRequestV3.EventInput event = new BrainRecommendationRequestV3.EventInput(
                request.eventTitle(), request.startDateCandidate(), request.startTimeCandidate(),
                request.endDateCandidate(), request.endTimeCandidate(), isAllDay,
                request.placeCandidate(), request.description()
        );
        String requestId = StringUtils.hasText(request.requestId())
                ? request.requestId().trim() : UUID.randomUUID().toString();
        return new BrainRecommendationRequestV3(
                requestId, Long.toString(userId), request.tempEventId(), request.draftRevision(),
                originalText, event,
                BrainRecommendationRequestV3.PreviewSnapshot.from(snapshot == null ? null : snapshot.preview())
        );
    }

    private void validateLatestRevision(long userId, RecommendationDTO.RecommendationReqDTO request) {
        try {
            if (!revisionRepository.isLatest(userId, request.tempEventId(), request.draftRevision())) {
                throw new BusinessException(RecommendationErrorCode.STALE_DRAFT_REVISION_409);
            }
        } catch (DataAccessException e) {
            log.warn("Latest draft revision lookup failed. draftRevision={}", request.draftRevision(), e);
        }
    }

    private RecommendationDTO.RecommendationResDTO mapResponse(
            RecommendationDTO.RecommendationReqDTO request,
            BrainRecommendationResponseV3 response
    ) {
        if (!isValidResponse(response)) {
            return fallbackResponse(request, response.requestId(), ERROR_INVALID_RESPONSE, "추천 서버 응답을 처리하지 못했습니다.");
        }
        List<RecommendationDTO.Warning> warnings = response.warnings().stream()
                .map(warning -> new RecommendationDTO.Warning(warning.code(), warning.message())).toList();
        if (response.status() == BrainRecommendationResponseV3.Status.ERROR) {
            BrainRecommendationResponseV3.Issue error = response.error();
            return fallbackResponse(request, response.requestId(), error.code(), error.message(), warnings);
        }

        List<RecommendationDTO.SuggestionItem> suggestions = new ArrayList<>();
        for (BrainRecommendationResponseV3.Item item : response.items()) {
            suggestions.add(toSuggestion(request, item, suggestions.size() + 1));
        }
        return RecommendationDTO.RecommendationResDTO.builder()
                .tempEventId(request.tempEventId())
                .draftRevision(request.draftRevision())
                .requestId(response.requestId())
                .suggestionStatus(suggestions.isEmpty() ? SuggestionStatus.EMPTY : SuggestionStatus.READY)
                .suggestions(suggestions)
                .message(response.message())
                .warnings(warnings)
                .errors(List.of())
                .build();
    }

    private boolean isValidResponse(BrainRecommendationResponseV3 response) {
        if (!"3.0".equals(response.contractVersion()) || response.status() == null
                || response.items() == null || response.warnings() == null || response.items().size() > 4) {
            return false;
        }
        if (response.warnings().stream().anyMatch(warning -> !isValidIssue(warning))) {
            return false;
        }
        if (response.status() == BrainRecommendationResponseV3.Status.ERROR) {
            return response.items().isEmpty() && response.message() == null && isValidIssue(response.error());
        }
        if (response.error() != null) {
            return false;
        }
        if (response.status() == BrainRecommendationResponseV3.Status.EMPTY) {
            return response.items().isEmpty() && response.message() == null;
        }
        if (response.items().isEmpty() || !StringUtils.hasText(response.message())
                || (response.status() == BrainRecommendationResponseV3.Status.PARTIAL && response.warnings().isEmpty())) {
            return false;
        }
        return response.items().stream().allMatch(item -> item != null && item.id() != null
                && StringUtils.hasText(item.title()) && item.dueDate() != null && item.dueTime() == null
                && item.source() != null)
                && response.items().stream().map(BrainRecommendationResponseV3.Item::id).distinct().count() == response.items().size();
    }

    private boolean isValidIssue(BrainRecommendationResponseV3.Issue issue) {
        return issue != null && StringUtils.hasText(issue.code()) && StringUtils.hasText(issue.message());
    }

    private RecommendationDTO.SuggestionItem toSuggestion(
            RecommendationDTO.RecommendationReqDTO request,
            BrainRecommendationResponseV3.Item item,
            int rank
    ) {
        BrainRecommendationResponseV3.Activity activity = item.activity();
        return RecommendationDTO.SuggestionItem.builder()
                .candidateId(item.id())
                .displayText(item.title())
                .itemType(ItemType.TIMED_ACTION)
                .displayDate(item.dueDate())
                .offsetDays((int) ChronoUnit.DAYS.between(request.startDateCandidate(), item.dueDate()))
                .selectionRank(rank)
                .parentTempEventId(request.tempEventId())
                .source(item.source().name())
                .activity(activity == null ? null : new RecommendationDTO.Activity(
                        activity.activityId(), activity.name(), activity.description(),
                        activity.resolution() == null ? null : activity.resolution().name()))
                .build();
    }

    private boolean registerLatestRevision(
            long userId,
            RecommendationDTO.RecommendationReqDTO request
    ) {
        try {
            return revisionRepository.saveIfLatest(
                    userId,
                    request.tempEventId(),
                    request.draftRevision()
            );
        } catch (DataAccessException e) {
            log.warn(
                    "Latest draft revision update failed; continuing request. " +
                            "tempEventId={}, draftRevision={}",
                    request.tempEventId(),
                    request.draftRevision(),
                    e
            );

            return true;
        }
    }

    // Brain 추천 처리 실패 시 ERROR 상태의 대체 응답 생성
    private RecommendationDTO.RecommendationResDTO fallbackResponse(
            RecommendationDTO.RecommendationReqDTO request,
            String requestId,
            String errorCode,
            String errorMessage
    ) {
        return fallbackResponse(request, requestId, errorCode, errorMessage, List.of());
    }

    private RecommendationDTO.RecommendationResDTO fallbackResponse(
            RecommendationDTO.RecommendationReqDTO request,
            String requestId,
            String errorCode,
            String errorMessage,
            List<RecommendationDTO.Warning> warnings
    ) {
        return RecommendationDTO.RecommendationResDTO.builder()
                .tempEventId(request.tempEventId())
                .draftRevision(request.draftRevision())
                .requestId(requestId)
                .suggestionStatus(SuggestionStatus.ERROR)
                .suggestions(List.of())
                .warnings(warnings)
                .errorCode(errorCode)
                .errors(List.of(errorMessage))
                .build();
    }
}
