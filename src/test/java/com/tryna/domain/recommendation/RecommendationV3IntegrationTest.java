package com.tryna.domain.recommendation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tryna.domain.event.controller.EventController;
import com.tryna.domain.event.service.EventParseService;
import com.tryna.domain.recommendation.controller.RecommendationController;
import com.tryna.domain.recommendation.repository.RecommendationRevisionRedisRepository;
import com.tryna.domain.recommendation.service.RecommendationService;
import com.tryna.global.config.BrainClientProperties;
import com.tryna.global.exception.GlobalExceptionHandler;
import com.tryna.infra.brain.BrainClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.http.HttpRequest;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.RestTemplate;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import org.springframework.http.HttpStatus;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RecommendationV3IntegrationTest {
    private static final String BRAIN_URL = "http://brain.test";
    private static final String SPRING_RECOMMENDATIONS = "/api/v1/recommendations";
    private static final String BRAIN_RECOMMENDATIONS = "/api/v3/recommendations";
    private static final String CANDIDATE_ID = "22a4fdc4-9cdf-4d16-9777-0e845ceb7313";
    private static final ObjectMapper JSON = new ObjectMapper();

    private MockMvc mvc;
    private MockRestServiceServer brain;
    private RecommendationRevisionRedisRepository revisions;

    @BeforeEach
    void setUp() {
        revisions = mock(RecommendationRevisionRedisRepository.class);
        when(revisions.saveIfLatest(any(Long.class), eq("tmp_001"), any(Integer.class))).thenReturn(true);
        when(revisions.isLatest(any(Long.class), eq("tmp_001"), any(Integer.class))).thenReturn(true);

        RestTemplate restTemplate = new RestTemplate();
        brain = MockRestServiceServer.bindTo(restTemplate).build();
        BrainClientProperties properties = new BrainClientProperties();
        properties.setBaseUrl(BRAIN_URL);
        properties.setApiKey("test-internal-key");
        BrainClient brainClient = new BrainClient(restTemplate, restTemplate, properties);

        mvc = MockMvcBuilders.standaloneSetup(
                new EventController(null, null, new EventParseService(brainClient), null, null),
                new RecommendationController(new RecommendationService(brainClient, revisions))
        ).setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void sendsEditedEventWithOriginalTextAndReceivesReadyCandidate() throws Exception {
        expectPreview();
        brain.expect(requestTo(BRAIN_URL + BRAIN_RECOMMENDATIONS))
                .andExpect(method(POST))
                .andExpect(header(BrainClient.INTERNAL_API_KEY_HEADER, "test-internal-key"))
                .andRespond(httpRequest -> {
                    JsonNode request = body(httpRequest);
                    assertThat(request.path("ownerId").asText()).isEqualTo("42");
                    assertThat(request.path("originalText").asText()).isEqualTo("내일 오후 3시 온라인 팀플 회의");
                    assertThat(request.at("/event/title").asText()).isEqualTo("온라인 팀 회의");
                    assertThat(request.at("/event/startDate").asText()).isEqualTo("2026-11-27");
                    assertThat(request.at("/event/startTime").asText()).isEqualTo("16:30:00");
                    assertThat(request.at("/event/isAllDay").booleanValue()).isFalse();
                    assertThat(request.has("timezone") || request.path("event").has("timezone")).isFalse();
                    assertThat(request.has("history")).isFalse();
                    assertThat(request.has("allowCommonKnowledgeProposal")).isFalse();
                    assertThat(request.has("parsingResult")).isFalse();
                    return withSuccess(ready(request.path("requestId").asText(), 1), APPLICATION_JSON)
                            .createResponse(httpRequest);
                });

        parsePreview();
        recommend(42L, 1, null, "내일 오후 3시 온라인 팀플 회의").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.suggestionStatus").value("READY"))
                .andExpect(jsonPath("$.data.suggestions[0].candidateId").value(CANDIDATE_ID))
                .andExpect(jsonPath("$.data.suggestions[0].displayText").value("회의 접속 링크 확인하기"))
                .andExpect(jsonPath("$.data.suggestions[0].source").value("LLM"))
                .andExpect(jsonPath("$.data.suggestions[0].activity.resolution").value("NEW"));
        brain.verify();
    }

    @Test
    void repeatedPreviewsDoNotOverrideTheCurrentRecommendationEvent() throws Exception {
        expectPreview("15:00:00");
        expectPreview("17:00:00");
        brain.expect(requestTo(BRAIN_URL + BRAIN_RECOMMENDATIONS)).andRespond(httpRequest -> {
            JsonNode request = body(httpRequest);
            assertThat(request.at("/event/startTime").asText()).isEqualTo("16:30:00");
            assertThat(request.has("parsingResult")).isFalse();
            return withSuccess(ready(request.path("requestId").asText(), 1), APPLICATION_JSON)
                    .createResponse(httpRequest);
        });

        parsePreview("첫 번째 회의 입력", "2026-11-27").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.startTime").value("15:00:00"));
        parsePreview("두 번째 회의 입력", "2026-11-27").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.startTime").value("17:00:00"));
        recommend(42L, 1).andExpect(status().isOk());
        brain.verify();
    }

    @Test
    void previewSucceedsWithoutAccessingRedis() throws Exception {
        expectPreview();
        when(revisions.saveIfLatest(any(Long.class), eq("tmp_001"), any(Integer.class)))
                .thenThrow(new RedisConnectionFailureException("Redis unavailable"));
        parsePreview("회의 입력", "2026-11-27").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.startTime").value("15:00:00"));
        verifyNoInteractions(revisions);
        brain.verify();
    }

    @Test
    void omitsPreviewWhenCallerUsesExistingRequestWithoutParsingResult() throws Exception {
        expectPreview();
        brain.expect(requestTo(BRAIN_URL + BRAIN_RECOMMENDATIONS)).andRespond(httpRequest -> {
            JsonNode request = body(httpRequest);
            assertThat(request.path("originalText").isNull()).isTrue();
            assertThat(request.has("parsingResult")).isFalse();
            assertThat(request.at("/event/title").asText()).isEqualTo("온라인 팀 회의");
            return withSuccess(ready(request.path("requestId").asText(), 1), APPLICATION_JSON)
                    .createResponse(httpRequest);
        });
        parsePreview();
        mvc.perform(post(SPRING_RECOMMENDATIONS)
                        .principal(new UsernamePasswordAuthenticationToken(42L, null, List.of()))
                        .contentType(APPLICATION_JSON)
                        .content("""
                                {"tempEventId":"tmp_001","draftRevision":1,"eventTitle":"온라인 팀 회의",
                                 "sourceType":"USER_NATURAL_LANGUAGE","startDateCandidate":"2026-11-27",
                                 "startTimeCandidate":"16:30:00","endDateCandidate":null,"endTimeCandidate":null,
                                 "startDateSource":"RELATIVE_EXPRESSION","placeCandidate":null,
                                 "description":null,"embeddingWords":["온라인","회의"]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.suggestionStatus").value("READY"))
                .andExpect(jsonPath("$.data.suggestions[0].displayText").value("회의 접속 링크 확인하기"))
                .andExpect(jsonPath("$.data.suggestions[0].sourceCode").value(nullValue()));
        brain.verify();
    }

    @Test
    void rejectsResponseWhenOwnersRevisionAdvancesDuringBrainCall() throws Exception {
        brain.expect(requestTo(BRAIN_URL + BRAIN_RECOMMENDATIONS)).andRespond(httpRequest -> {
            when(revisions.isLatest(42L, "tmp_001", 1)).thenReturn(false);
            return withSuccess(ready(body(httpRequest).path("requestId").asText(), 1), APPLICATION_JSON)
                    .createResponse(httpRequest);
        });
        recommend(42L, 1).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE_DRAFT_REVISION_409"));
        brain.verify();
    }

    @ParameterizedTest
    @CsvSource({",2026-11-27", "2026-11-28,2026-11-28"})
    void sendsEndDateForTimeRange(String endDateCandidate, String expectedEndDate) throws Exception {
        brain.expect(requestTo(BRAIN_URL + BRAIN_RECOMMENDATIONS)).andRespond(httpRequest -> {
            JsonNode request = body(httpRequest);
            assertThat(request.at("/event/startDate").asText()).isEqualTo("2026-11-27");
            assertThat(request.at("/event/startTime").asText()).isEqualTo("15:00:00");
            assertThat(request.at("/event/endDate").asText()).isEqualTo(expectedEndDate);
            assertThat(request.at("/event/endTime").asText()).isEqualTo("16:00:00");
            return withSuccess(ready(request.path("requestId").asText(), 1), APPLICATION_JSON)
                    .createResponse(httpRequest);
        });
        mvc.perform(post(SPRING_RECOMMENDATIONS)
                        .principal(new UsernamePasswordAuthenticationToken(42L, null, List.of()))
                        .contentType(APPLICATION_JSON)
                        .content("""
                                {"tempEventId":"tmp_001","draftRevision":1,"eventTitle":"금요일 3시부터 4시까지 팀플 회의",
                                 "sourceType":"USER_NATURAL_LANGUAGE","startDateCandidate":"2026-11-27",
                                 "startTimeCandidate":"15:00:00","endDateCandidate":%s,"endTimeCandidate":"16:00:00"}
                                """.formatted(JSON.writeValueAsString(endDateCandidate))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.suggestionStatus").value("READY"));
        brain.verify();
    }

    @Test
    void doesNotCallBrainWhenRevisionRegistrationFails() throws Exception {
        when(revisions.saveIfLatest(42L, "tmp_001", 1))
                .thenThrow(new RedisConnectionFailureException("Valkey unavailable"));

        recommend(42L, 1).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.suggestionStatus").value("ERROR"))
                .andExpect(jsonPath("$.data.errorCode").value("D100_REVISION_UNAVAILABLE"))
                .andExpect(jsonPath("$.data.suggestions").isEmpty());
        brain.verify();
    }

    @Test
    void doesNotCallBrainWhenRevisionRegistrationIsRejected() throws Exception {
        when(revisions.saveIfLatest(42L, "tmp_001", 1)).thenReturn(false);

        recommend(42L, 1).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE_DRAFT_REVISION_409"));
        brain.verify();
    }

    @Test
    void discardsBrainResponseWhenRevisionLookupFails() throws Exception {
        brain.expect(requestTo(BRAIN_URL + BRAIN_RECOMMENDATIONS)).andRespond(httpRequest -> {
            when(revisions.isLatest(42L, "tmp_001", 1))
                    .thenThrow(new RedisConnectionFailureException("Valkey unavailable"));
            return withSuccess(ready(body(httpRequest).path("requestId").asText(), 1), APPLICATION_JSON)
                    .createResponse(httpRequest);
        });

        recommend(42L, 1).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.suggestionStatus").value("ERROR"))
                .andExpect(jsonPath("$.data.errorCode").value("D100_REVISION_UNAVAILABLE"))
                .andExpect(jsonPath("$.data.suggestions").isEmpty());
        brain.verify();
    }

    @Test
    void returnsDateWithoutInventingExecutionTime() throws Exception {
        brain.expect(requestTo(BRAIN_URL + BRAIN_RECOMMENDATIONS)).andRespond(httpRequest -> {
            String requestId = body(httpRequest).path("requestId").asText();
            return withSuccess(ready(requestId, 1), APPLICATION_JSON).createResponse(httpRequest);
        });

        recommend(42L, 1).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.suggestions[0].itemType").value("TIMED_ACTION"))
                .andExpect(jsonPath("$.data.suggestions[0].displayDate").value("2026-11-26"))
                .andExpect(jsonPath("$.data.suggestions[0].offsetDays").value(-1))
                .andExpect(jsonPath("$.data.suggestions[0].displayTime").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.data.suggestions[0].sourceCode").value(nullValue()));
        brain.verify();
    }

    @Test
    void displaysPartialItemsAndWarnings() throws Exception {
        brain.expect(requestTo(BRAIN_URL + BRAIN_RECOMMENDATIONS)).andRespond(httpRequest -> {
            String requestId = body(httpRequest).path("requestId").asText();
            String partial = ready(requestId, 1).replace("\"status\":\"READY\"", "\"status\":\"PARTIAL\"")
                    .replace("\"warnings\":[]", "\"warnings\":[{\"code\":\"GRAPH_LOOKUP_FAILED\",\"message\":\"Lookup failed\"}]");
            return withSuccess(partial, APPLICATION_JSON).createResponse(httpRequest);
        });
        recommend(42L, 1).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.suggestionStatus").value("READY"))
                .andExpect(jsonPath("$.data.suggestions[0].candidateId").value(CANDIDATE_ID))
                .andExpect(jsonPath("$.data.warnings[0].code").value("GRAPH_LOOKUP_FAILED"));
        brain.verify();
    }

    @ParameterizedTest
    @ValueSource(strings = {"EMPTY", "ERROR"})
    void distinguishesEmptyAndErrorResponses(String brainStatus) throws Exception {
        brain.expect(requestTo(BRAIN_URL + BRAIN_RECOMMENDATIONS)).andRespond(httpRequest -> {
            String requestId = body(httpRequest).path("requestId").asText();
            String error = brainStatus.equals("ERROR") ? "{\"code\":\"TIMEOUT\",\"message\":\"LLM timeout\"}" : "null";
            String response = """
                    {"contractVersion":"3.0","requestId":"%s","tempEventId":"tmp_001","draftRevision":1,
                     "status":"%s","message":null,"items":[],"warnings":[],"error":%s}
                    """.formatted(requestId, brainStatus, error);
            return withSuccess(response, APPLICATION_JSON).createResponse(httpRequest);
        });
        ResultActions result = recommend(42L, 1).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.suggestionStatus").value(brainStatus))
                .andExpect(jsonPath("$.data.suggestions").isEmpty());
        if (brainStatus.equals("ERROR")) {
            result.andExpect(jsonPath("$.data.errorCode").value("TIMEOUT"));
        }
        brain.verify();
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 422, 500})
    void handlesBrainHttpErrors(int httpStatus) throws Exception {
        brain.expect(requestTo(BRAIN_URL + BRAIN_RECOMMENDATIONS))
                .andRespond(withStatus(HttpStatus.valueOf(httpStatus)).body("{\"success\":false,\"code\":\"COMMON\"}")
                        .contentType(APPLICATION_JSON));
        String expectedCode = switch (httpStatus) {
            case 401 -> "D100_BRAIN_AUTH_FAILED";
            case 422 -> "D100_BRAIN_REQUEST_INVALID";
            default -> "D100_BRAIN_SERVER_ERROR";
        };
        recommend(42L, 1).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.suggestionStatus").value("ERROR"))
                .andExpect(jsonPath("$.data.errorCode").value(expectedCode));
        brain.verify();
    }

    @Test
    void reusesSuppliedRequestIdForRetry() throws Exception {
        String retryId = "recommendation-meeting-001";
        brain.expect(org.springframework.test.web.client.ExpectedCount.twice(), requestTo(BRAIN_URL + BRAIN_RECOMMENDATIONS))
                .andRespond(httpRequest -> {
                    assertThat(body(httpRequest).path("requestId").asText()).isEqualTo(retryId);
                    return withSuccess(ready(retryId, 1), APPLICATION_JSON).createResponse(httpRequest);
                });
        recommend(42L, 1, retryId).andExpect(jsonPath("$.data.requestId").value(retryId));
        recommend(42L, 1, retryId).andExpect(jsonPath("$.data.requestId").value(retryId));
        brain.verify();
    }

    @Test
    void generatesStableRequestIdForExistingClientsAndChangesItWhenRequestDataChanges() throws Exception {
        List<String> generatedIds = new ArrayList<>();
        brain.expect(org.springframework.test.web.client.ExpectedCount.times(5), requestTo(BRAIN_URL + BRAIN_RECOMMENDATIONS))
                .andRespond(httpRequest -> {
                    JsonNode request = body(httpRequest);
                    String requestId = request.path("requestId").asText();
                    generatedIds.add(requestId);
                    return withSuccess(ready(requestId, request.path("draftRevision").asInt()), APPLICATION_JSON)
                            .createResponse(httpRequest);
                });

        recommend(42L, 1).andExpect(status().isOk());
        recommend(42L, 1).andExpect(status().isOk());
        recommend(42L, 1, null, "수정된 원문").andExpect(status().isOk());
        recommend(42L, 2).andExpect(status().isOk());
        recommend(43L, 1).andExpect(status().isOk());

        assertThat(generatedIds.get(0)).isEqualTo(generatedIds.get(1));
        assertThat(List.of(generatedIds.get(0), generatedIds.get(2), generatedIds.get(3), generatedIds.get(4)))
                .doesNotHaveDuplicates();
        brain.verify();
    }

    @Test
    void rejectsReadyResponseForDifferentRequestId() throws Exception {
        brain.expect(requestTo(BRAIN_URL + BRAIN_RECOMMENDATIONS)).andRespond(withSuccess(
                ready("8e01f4dc-f462-40ba-837c-27af52fbd111", 1), APPLICATION_JSON
        ));

        recommend(42L, 1).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.suggestionStatus").value("ERROR"))
                .andExpect(jsonPath("$.data.errorCode").value("D100_BRAIN_RESPONSE_MISMATCH"))
                .andExpect(jsonPath("$.data.suggestions").isEmpty());
        brain.verify();
    }

    private void expectPreview() {
        expectPreview("15:00:00");
    }

    private void expectPreview(String startTime) {
        brain.expect(requestTo(BRAIN_URL + "/api/v1/event-previews"))
                .andRespond(withSuccess("""
                        {"tempEventId":"tmp_001","draftRevision":1,"eventTitle":"온라인 팀플 회의",
                         "startDate":"2026-11-27","startTime":"%s","dateSource":"RELATIVE_EXPRESSION",
                         "toEmbedding":["온라인","회의"],"isAllDayCandidate":false,
                         "needsConfirmation":false,"warnings":[]}
                        """.formatted(startTime), APPLICATION_JSON));
    }

    private void parsePreview() throws Exception {
        parsePreview("내일 오후 3시 온라인 팀플 회의", null).andExpect(status().isOk());
    }

    private ResultActions parsePreview(String originalText, String selectedDate) throws Exception {
        return mvc.perform(post("/api/v1/events/parse")
                        .principal(new UsernamePasswordAuthenticationToken(42L, null, List.of()))
                        .contentType(APPLICATION_JSON)
                        .content("""
                                {"tempEventId":"tmp_001","eventTitle":%s,"draftRevision":1,"selectedDate":%s}
                                """.formatted(JSON.writeValueAsString(originalText), JSON.writeValueAsString(selectedDate))));
    }

    private ResultActions recommend(long userId, int revision) throws Exception {
        return recommend(userId, revision, null);
    }

    private ResultActions recommend(long userId, int revision, String requestId) throws Exception {
        return recommend(userId, revision, requestId, null);
    }

    private ResultActions recommend(long userId, int revision, String requestId, String originalText) throws Exception {
        return mvc.perform(post(SPRING_RECOMMENDATIONS)
                .principal(new UsernamePasswordAuthenticationToken(userId, null, List.of()))
                .contentType(APPLICATION_JSON)
                .content("""
                        {"tempEventId":"tmp_001","draftRevision":%d,"eventTitle":"온라인 팀 회의",
                         "sourceType":"USER_NATURAL_LANGUAGE","startDateCandidate":"2026-11-27",
                         "startTimeCandidate":"16:30:00","ownerId":"123","requestId":%s,"originalText":%s}
                        """.formatted(revision, JSON.writeValueAsString(requestId), JSON.writeValueAsString(originalText))));
    }

    private JsonNode body(HttpRequest request) throws IOException {
        return JSON.readTree(((MockClientHttpRequest) request).getBodyAsString());
    }

    private String ready(String requestId, int revision) {
        return """
                {"contractVersion":"3.0","harnessVersion":"0.12.1","requestId":"%s","tempEventId":"tmp_001",
                 "eventId":null,"draftRevision":%d,"status":"READY","message":"회의 링크를 미리 확인하세요.",
                 "event":{"title":"온라인 팀 회의","startDate":"2026-11-27","timezone":"Asia/Seoul"},
                 "items":[{"id":"%s","title":"회의 접속 링크 확인하기","dueDate":"2026-11-26","dueTime":null,
                            "source":"LLM","activity":{"resolution":"NEW","name":"회의 참여","activityId":null}}],
                 "warnings":[],"error":null,"processing":{"durationMs":120,"llmDurationMs":90,"llmAttemptCount":1}}
                """.formatted(requestId, revision, CANDIDATE_ID);
    }
}
