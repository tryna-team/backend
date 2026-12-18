package com.tryna.domain.recommendation.constants;

public final class RecommendationRedisKey {
    private static final String LEGACY_LATEST_REVISION_PREFIX =
            "recommendation:latest-revision:";
    private static final String V3_LATEST_REVISION_PREFIX =
            "recommendation-v3:latest-revision:";

    private RecommendationRedisKey() {
    }

    public static String latestRevision(long userId, String tempEventId) {
        return V3_LATEST_REVISION_PREFIX + userId + ":" + tempEventId;
    }

    public static String legacyLatestRevision(String tempEventId) {
        return LEGACY_LATEST_REVISION_PREFIX + tempEventId;
    }
}
