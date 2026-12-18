package com.tryna.domain.recommendation.constants;

public final class RecommendationRedisKey {
    private static final String LATEST_REVISION_PREFIX =
            "recommendation:latest-revision:";

    private RecommendationRedisKey() {
    }

    public static String latestRevision(long userId, String tempEventId) {
        return LATEST_REVISION_PREFIX + userId + ":" + tempEventId;
    }
}
