package com.tryna.domain.recommendation.repository;

import com.tryna.domain.recommendation.constants.RecommendationRedisKey;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.util.List;

@Repository
@RequiredArgsConstructor
@Slf4j
public class RecommendationRevisionRedisRepository {

    private static final long TTL_SECONDS = Duration.ofHours(24).toSeconds();

    private static final DefaultRedisScript<Long> SAVE_IF_LATEST_SCRIPT =
            new DefaultRedisScript<>("""
                local current = redis.call('GET', KEYS[1])
                local incoming = tonumber(ARGV[1])

                if not current or incoming >= tonumber(current) then
                    redis.call('SET', KEYS[1], ARGV[1], 'EX', ARGV[2])
                    return 1
                end

                return 0
                """, Long.class);

    private final StringRedisTemplate redisTemplate;

    public boolean isLatest(long userId, String tempEventId, int draftRevision) {
        // 응답 수신 후에는 현재 사용자의 V3 revision만 확인한다.
        String current = redisTemplate.opsForValue().get(RecommendationRedisKey.latestRevision(userId, tempEventId));
        return current != null && draftRevision == Integer.parseInt(current);
    }

    public boolean saveIfLatest(
            long userId,
            String tempEventId,
            Integer draftRevision
    ) {
        String key = RecommendationRedisKey.latestRevision(userId, tempEventId);
        if (!saveIfLatest(key, draftRevision)) {
            return false;
        }

        // V1 호환 키는 단조 증가만 유지하며 V3 요청의 허용 여부는 사용자별 키로 결정한다.
        try {
            saveIfLatest(RecommendationRedisKey.legacyLatestRevision(tempEventId), draftRevision);
        } catch (DataAccessException e) {
            log.warn("Legacy draft revision update failed. tempEventId={}, draftRevision={}",
                    tempEventId, draftRevision, e);
        }
        return true;
    }

    private boolean saveIfLatest(String key, Integer draftRevision) {
        Long result = redisTemplate.execute(
                SAVE_IF_LATEST_SCRIPT,
                List.of(key),
                draftRevision.toString(),
                Long.toString(TTL_SECONDS)
        );

        if (result == null) {
            throw new DataAccessResourceFailureException("Draft revision write could not be confirmed");
        }
        return Long.valueOf(1L).equals(result);
    }
}
