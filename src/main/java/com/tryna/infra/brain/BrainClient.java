package com.tryna.infra.brain;

import com.tryna.global.config.BrainClientProperties;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

@Component
public class BrainClient {

    public static final String INTERNAL_API_KEY_HEADER = "X-Internal-Api-Key";

    private final RestTemplate restTemplate;
    private final RestTemplate recommendationRestTemplate;
    private final BrainClientProperties properties;

    public BrainClient(
            @Qualifier("brainRestTemplate") RestTemplate restTemplate,
            @Qualifier("brainRecommendationRestTemplate") RestTemplate recommendationRestTemplate,
            BrainClientProperties properties
    ) {
        this.restTemplate = restTemplate;
        this.recommendationRestTemplate = recommendationRestTemplate;
        this.properties = properties;
    }

    public String getBaseUrl() {
        return properties.getBaseUrl();
    }

    public HttpHeaders createInternalHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.set(INTERNAL_API_KEY_HEADER, properties.getApiKey());
        return headers;
    }

    public <T> ResponseEntity<T> exchange(
            String path,
            HttpMethod method,
            HttpEntity<?> entity,
            Class<T> responseType
    ) {
        return exchange(restTemplate, path, method, entity, responseType);
    }

    public <T> ResponseEntity<T> exchangeRecommendation(
            String path,
            HttpMethod method,
            HttpEntity<?> entity,
            Class<T> responseType
    ) {
        return exchange(recommendationRestTemplate, path, method, entity, responseType);
    }

    private <T> ResponseEntity<T> exchange(
            RestTemplate client,
            String path,
            HttpMethod method,
            HttpEntity<?> entity,
            Class<T> responseType
    ) {
        HttpHeaders headers = createInternalHeaders();
        Object body = null;

        if (entity != null) {
            if (entity.getHeaders() != null) {
                entity.getHeaders().forEach((name, values) -> {
                    if (!INTERNAL_API_KEY_HEADER.equalsIgnoreCase(name)) {
                        headers.addAll(name, values);
                    }
                });
            }
            body = entity.getBody();
        }

        HttpEntity<?> requestEntity = new HttpEntity<>(body, headers);
        return client.exchange(
                properties.getBaseUrl() + path,
                method,
                requestEntity,
                responseType
        );
    }
}
