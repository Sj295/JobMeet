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
 * 严格设置连接超时 (3s) 与读取超时 (默认 >= 18s，高于 Python LLM 超时)，调用失败返回 Optional.empty() 交由业务侧触发确定性降级兜底。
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
            log.warn("Python AI POST {} degraded to fallback: {}", path, ex.getMessage());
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
            log.warn("Python AI GET {} degraded to fallback: {}", path, ex.getMessage());
            return Optional.empty();
        }
    }
}
