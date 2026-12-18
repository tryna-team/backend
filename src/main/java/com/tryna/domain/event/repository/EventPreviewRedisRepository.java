package com.tryna.domain.event.repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tryna.domain.event.dto.EventParseResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import java.time.Duration;

@Repository
@RequiredArgsConstructor
@Slf4j
public class EventPreviewRedisRepository {
    private static final Duration TTL = Duration.ofHours(24);
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final StringRedisTemplate redisTemplate;

    public void save(long userId, String originalText, EventParseResponse preview) {
        String key = key(userId, preview.tempEventId(), preview.draftRevision());
        try {
            String value = OBJECT_MAPPER.writeValueAsString(new Snapshot(originalText, preview));
            redisTemplate.opsForValue().set(key, value, TTL);
        } catch (DataAccessException | JsonProcessingException e) {
            log.warn("Unable to cache event preview. draftRevision={}", preview.draftRevision(), e);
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
        return "event:preview:" + userId + ":" + tempEventId + ":" + draftRevision;
    }

    public record Snapshot(String originalText, EventParseResponse preview) {}
}
