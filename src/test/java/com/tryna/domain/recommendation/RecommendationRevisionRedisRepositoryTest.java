package com.tryna.domain.recommendation;

import com.tryna.domain.recommendation.constants.RecommendationRedisKey;
import com.tryna.domain.recommendation.repository.RecommendationRevisionRedisRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.inOrder;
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
    void acceptsCurrentOwnerRevisionEvenWhenLegacyKeyIsNewer() {
        when(redis.execute(any(RedisScript.class), eq(List.of(SCOPED_KEY)), eq("4"), eq("86400")))
                .thenReturn(1L);
        when(redis.execute(any(RedisScript.class), eq(List.of(LEGACY_KEY)), eq("4"), eq("86400")))
                .thenReturn(0L);

        assertThat(repository.saveIfLatest(USER_ID, DRAFT_ID, 4)).isTrue();
        InOrder order = inOrder(redis);
        order.verify(redis).execute(any(RedisScript.class), eq(List.of(SCOPED_KEY)), eq("4"), eq("86400"));
        order.verify(redis).execute(any(RedisScript.class), eq(List.of(LEGACY_KEY)), eq("4"), eq("86400"));
        when(values.get(SCOPED_KEY)).thenReturn("4");
        assertThat(repository.isLatest(USER_ID, DRAFT_ID, 4)).isTrue();
    }

    @Test
    void writesBothKeysForRequestsDuringRollingDeployment() {
        when(redis.execute(any(RedisScript.class), eq(List.of(LEGACY_KEY)), eq("6"), eq("86400")))
                .thenReturn(1L);
        when(redis.execute(any(RedisScript.class), eq(List.of(SCOPED_KEY)), eq("6"), eq("86400")))
                .thenReturn(1L);

        assertThat(repository.saveIfLatest(USER_ID, DRAFT_ID, 6)).isTrue();
        InOrder order = inOrder(redis);
        order.verify(redis).execute(any(RedisScript.class), eq(List.of(SCOPED_KEY)), eq("6"), eq("86400"));
        order.verify(redis).execute(any(RedisScript.class), eq(List.of(LEGACY_KEY)), eq("6"), eq("86400"));

        when(values.get(SCOPED_KEY)).thenReturn("6");
        when(values.get(LEGACY_KEY)).thenReturn("7");
        assertThat(repository.isLatest(USER_ID, DRAFT_ID, 6)).isTrue();
        verify(values, never()).get(LEGACY_KEY);

        when(values.get(SCOPED_KEY)).thenReturn("7");
        assertThat(repository.isLatest(USER_ID, DRAFT_ID, 6)).isFalse();
    }

    @Test
    void leavesLegacyKeyUntouchedWhenScopedWriteFails() {
        when(redis.execute(any(RedisScript.class), eq(List.of(SCOPED_KEY)), eq("6"), eq("86400")))
                .thenThrow(new RedisConnectionFailureException("Valkey unavailable"));

        assertThatThrownBy(() -> repository.saveIfLatest(USER_ID, DRAFT_ID, 6))
                .isInstanceOf(RedisConnectionFailureException.class);
        verify(redis, never()).execute(any(RedisScript.class), eq(List.of(LEGACY_KEY)), any(), any());
    }

    @Test
    void leavesLegacyKeyUntouchedWhenScopedWriteCannotBeConfirmed() {
        when(redis.execute(any(RedisScript.class), eq(List.of(SCOPED_KEY)), eq("6"), eq("86400")))
                .thenReturn(null);

        assertThatThrownBy(() -> repository.saveIfLatest(USER_ID, DRAFT_ID, 6))
                .isInstanceOf(DataAccessResourceFailureException.class);
        verify(redis, never()).execute(any(RedisScript.class), eq(List.of(LEGACY_KEY)), any(), any());
    }

    @Test
    void leavesLegacyKeyUntouchedWhenOwnerRevisionIsAlreadyNewer() {
        when(redis.execute(any(RedisScript.class), eq(List.of(SCOPED_KEY)), eq("6"), eq("86400")))
                .thenReturn(0L);

        assertThat(repository.saveIfLatest(USER_ID, DRAFT_ID, 6)).isFalse();
        verify(redis, never()).execute(any(RedisScript.class), eq(List.of(LEGACY_KEY)), any(), any());
    }

    @Test
    void scopedWatermarkStillInvalidatesOlderResponsesWhenLegacyWriteFails() {
        when(redis.execute(any(RedisScript.class), eq(List.of(SCOPED_KEY)), eq("6"), eq("86400")))
                .thenReturn(1L);
        when(redis.execute(any(RedisScript.class), eq(List.of(LEGACY_KEY)), eq("6"), eq("86400")))
                .thenThrow(new RedisConnectionFailureException("Valkey unavailable"));

        assertThat(repository.saveIfLatest(USER_ID, DRAFT_ID, 6)).isTrue();
        when(values.get(SCOPED_KEY)).thenReturn("6");
        assertThat(repository.isLatest(USER_ID, DRAFT_ID, 5)).isFalse();
        assertThat(repository.isLatest(USER_ID, DRAFT_ID, 6)).isTrue();
    }

    @Test
    void cannotConfirmFreshnessIfScopedWatermarkIsMissingOrOlder() {
        when(values.get(SCOPED_KEY)).thenReturn(null, "5");

        assertThat(repository.isLatest(USER_ID, DRAFT_ID, 6)).isFalse();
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
