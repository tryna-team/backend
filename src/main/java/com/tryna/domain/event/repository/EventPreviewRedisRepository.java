package com.tryna.domain.event.repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tryna.domain.event.dto.EventParseRequest;
import com.tryna.domain.event.dto.EventParseResponse;
import com.tryna.global.exception.BusinessException;
import com.tryna.global.exception.EventErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

@Repository
@RequiredArgsConstructor
@Slf4j
public class EventPreviewRedisRepository {
    private static final Duration TTL = Duration.ofHours(24);
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final DefaultRedisScript<String> SAVE_OR_GET_SCRIPT = new DefaultRedisScript<>("""
            local existing = redis.call('GET', KEYS[1])
            if existing then
                return existing
            end
            redis.call('SET', KEYS[1], ARGV[1], 'EX', ARGV[2])
            return ARGV[1]
            """, String.class);

    private final StringRedisTemplate redisTemplate;

    public EventParseResponse saveOrGet(long userId, EventParseRequest request, EventParseResponse preview) {
        String key = key(userId, preview.tempEventId(), preview.draftRevision());
        String selectedDate = request.selectedDate() == null ? null : request.selectedDate().toString();
        Snapshot incoming = new Snapshot(request.eventTitle(), selectedDate, preview);
        try {
            String value = redisTemplate.execute(SAVE_OR_GET_SCRIPT, List.of(key),
                    OBJECT_MAPPER.writeValueAsString(incoming), Long.toString(TTL.toSeconds()));
            if (value == null) {
                throw new BusinessException(EventErrorCode.C102_EVENT_PARSE_500);
            }
            Snapshot stored = OBJECT_MAPPER.readValue(value, Snapshot.class);
            if (stored == null || stored.preview() == null) {
                throw new BusinessException(EventErrorCode.C102_EVENT_PARSE_500);
            }
            if (!Objects.equals(incoming.originalText(), stored.originalText())
                    || !Objects.equals(incoming.selectedDate(), stored.selectedDate())) {
                throw new BusinessException(EventErrorCode.C103_DRAFT_REVISION_CONFLICT_409);
            }
            return stored.preview();
        } catch (DataAccessException | JsonProcessingException e) {
            log.warn("Unable to cache event preview. draftRevision={}", preview.draftRevision(), e);
            throw new BusinessException(EventErrorCode.C102_EVENT_PARSE_500);
        }
    }

    public Snapshot find(long userId, String tempEventId, int draftRevision) {
        try {
            String value = redisTemplate.opsForValue().get(key(userId, tempEventId, draftRevision));
            return value == null ? null : OBJECT_MAPPER.readValue(value, Snapshot.class);
        } catch (DataAccessException | JsonProcessingException e) {
            log.warn("Unable to read cached event preview. draftRevision={}", draftRevision, e);
            return null;
        }
    }

    private String key(long userId, String tempEventId, int draftRevision) {
        return "event:preview-bound:" + userId + ":" + tempEventId + ":" + draftRevision;
    }

    public record Snapshot(String originalText, String selectedDate, EventParseResponse preview) {}
}
