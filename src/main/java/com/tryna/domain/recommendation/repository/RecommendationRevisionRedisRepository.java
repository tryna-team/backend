package com.tryna.domain.recommendation.repository;

import com.tryna.domain.recommendation.constants.RecommendationRedisKey;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.util.List;

@Repository
@RequiredArgsConstructor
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
        return isLatest(RecommendationRedisKey.latestRevision(userId, tempEventId), draftRevision)
                && isLatest(RecommendationRedisKey.legacyLatestRevision(tempEventId), draftRevision);
    }

    private boolean isLatest(String key, int draftRevision) {
        String current = redisTemplate.opsForValue().get(key);
        return current == null || draftRevision >= Integer.parseInt(current);
    }

    public boolean saveIfLatest(
            long userId,
            String tempEventId,
            Integer draftRevision
    ) {
        String key = RecommendationRedisKey.latestRevision(userId, tempEventId);
        // V1/V3 혼재 운영 및 롤백 동안 기존 revision 값도 단조 증가시킨다.
        // 과거 키에는 사용자 정보가 없어 이전 API 종료 전까지 호환성을 유지한다.
        return isLatest(key, draftRevision)
                && saveIfLatest(RecommendationRedisKey.legacyLatestRevision(tempEventId), draftRevision)
                && saveIfLatest(key, draftRevision);
    }

    private boolean saveIfLatest(String key, Integer draftRevision) {
        Long result = redisTemplate.execute(
                SAVE_IF_LATEST_SCRIPT,
                List.of(key),
                draftRevision.toString(),
                Long.toString(TTL_SECONDS)
        );

        return Long.valueOf(1L).equals(result);
    }
}
