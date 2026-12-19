package com.tryna.domain.recommendation;

import com.tryna.domain.recommendation.constants.RecommendationRedisKey;
import com.tryna.domain.recommendation.repository.RecommendationRevisionRedisRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RecommendationRevisionRedisRepositoryTest {
    private static final long USER_ID = 42L;
    private static final String DRAFT_ID = "tmp_001";
    private static final String LEGACY_KEY = RecommendationRedisKey.legacyLatestRevision(DRAFT_ID);
    private static final String SCOPED_KEY = RecommendationRedisKey.latestRevision(USER_ID, DRAFT_ID);

    private StringRedisTemplate redis;
    private ValueOperations<String, String> values;
    private RecommendationRevisionRedisRepository repository;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        redis = mock(StringRedisTemplate.class);
        values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        repository = new RecommendationRevisionRedisRepository(redis);
    }

    @Test
    void rejectsOlderRevisionFromLegacyKeyDuringCutover() {
        when(values.get(LEGACY_KEY)).thenReturn("5");
        when(redis.execute(any(RedisScript.class), eq(List.of(LEGACY_KEY)), eq("4"), eq("86400")))
                .thenReturn(0L);

        assertThat(repository.saveIfLatest(USER_ID, DRAFT_ID, 4)).isFalse();
        verify(redis, never()).execute(any(RedisScript.class), eq(List.of(SCOPED_KEY)), any(), any());
    }

    @Test
    void writesBothKeysForRequestsDuringRollingDeployment() {
        when(redis.execute(any(RedisScript.class), eq(List.of(LEGACY_KEY)), eq("6"), eq("86400")))
                .thenReturn(1L);
        when(redis.execute(any(RedisScript.class), eq(List.of(SCOPED_KEY)), eq("6"), eq("86400")))
                .thenReturn(1L);

        assertThat(repository.saveIfLatest(USER_ID, DRAFT_ID, 6)).isTrue();
        verify(redis).execute(any(RedisScript.class), eq(List.of(LEGACY_KEY)), eq("6"), eq("86400"));
        verify(redis).execute(any(RedisScript.class), eq(List.of(SCOPED_KEY)), eq("6"), eq("86400"));

        when(values.get(SCOPED_KEY)).thenReturn("6");
        when(values.get(LEGACY_KEY)).thenReturn("7");
        assertThat(repository.isLatest(USER_ID, DRAFT_ID, 6)).isTrue();
        verify(values, never()).get(LEGACY_KEY);

        when(values.get(SCOPED_KEY)).thenReturn("7");
        assertThat(repository.isLatest(USER_ID, DRAFT_ID, 6)).isFalse();
    }

    @Test
    void legacyCallerCannotAddressScopedKeyWithCraftedDraftId() {
        assertThat(RecommendationRedisKey.legacyLatestRevision(USER_ID + ":" + DRAFT_ID))
                .isNotEqualTo(SCOPED_KEY);
        assertThat(RecommendationRedisKey.latestRevision(43L, DRAFT_ID))
                .isNotEqualTo(SCOPED_KEY);
    }
}
