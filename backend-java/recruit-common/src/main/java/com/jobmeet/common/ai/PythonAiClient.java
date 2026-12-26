package com.jobmeet.common.ai;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;

/**
 * 统一调用独立 Python AI/Agent 服务 (FastAPI + LangGraph) 的客户端。
 * 请求失败时由业务侧决定能否降级。避免在日志中输出含用户输入的响应体。
 */
public class PythonAiClient {

    private static final Logger log = LoggerFactory.getLogger(PythonAiClient.class);

    private final RestClient restClient;

    public PythonAiClient(String baseUrl, int readTimeoutMs) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofMillis(Math.max(2000, readTimeoutMs)));
        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .build();
    }

    public Optional<Map<String, Object>> post(String path, Object body) {
        return post(path, body, Map.of());
    }

    public Optional<Map<String, Object>> post(String path, Object body, Map<String, String> headers) {
        try {
            Map<String, Object> response = restClient.post()
                    .uri(path)
                    .contentType(MediaType.APPLICATION_JSON)
                    .headers(h -> {
                        if (headers != null) {
                            headers.forEach((k, v) -> {
                                if (k != null && v != null) {
                                    h.set(k, v);
                                }
                            });
                        }
                    })
                    .body(body)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});
            return Optional.ofNullable(response);
        } catch (Exception ex) {
            log.warn("Python AI POST {} failed: {}", path, ex.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    public Optional<Map<String, Object>> get(String path) {
        try {
            Map<String, Object> response = restClient.get()
                    .uri(path)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});
            return Optional.ofNullable(response);
        } catch (Exception ex) {
            log.warn("Python AI GET {} failed: {}", path, ex.getClass().getSimpleName());
            return Optional.empty();
        }
    }
}
