package vn.rikkei.helpdesk.ai;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import vn.rikkei.helpdesk.common.BusinessException;

/** Gọi API Chat Completions kiểu OpenAI bằng java.net.http.HttpClient. */
@Component
public class OpenAiCompatibleLlmClient implements LlmClient {

    private static final Logger log = LoggerFactory.getLogger(OpenAiCompatibleLlmClient.class);
    private static final long MAX_RETRY_AFTER_MS = 3000L;
    private static final long DEFAULT_RETRY_AFTER_MS = 1000L;

    private final LlmProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public OpenAiCompatibleLlmClient(LlmProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(properties.timeoutSeconds()))
                .build();
    }

    @Override
    public String chatCompletion(String systemPrompt, String userPrompt) {
        String payload = serializePayload(systemPrompt, userPrompt);
        HttpRequest request = buildRequest(payload);

        HttpResponse<String> response = sendOnce(request);
        if (response.statusCode() == 429) {
            sleepForRateLimit(response.headers().firstValue("Retry-After"));
            response = sendOnce(request);
        }

        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            log.warn("LLM trả mã HTTP {}", response.statusCode());
            throw unavailableException();
        }

        return extractAssistantContent(response.body());
    }

    private String serializePayload(String systemPrompt, String userPrompt) {
        Map<String, Object> body = Map.of(
                "model", properties.model(),
                "temperature", 0.2,
                "response_format", Map.of("type", "json_object"),
                "messages", List.of(
                        Map.of("role", "system", "content", systemPrompt),
                        Map.of("role", "user", "content", userPrompt)));
        try {
            return objectMapper.writeValueAsString(body);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Không thể tạo JSON request cho LLM", ex);
        }
    }

    private HttpRequest buildRequest(String payload) {
        String baseUrl = properties.baseUrl() == null ? "" : properties.baseUrl().trim().replaceAll("/+$", "");
        URI uri;
        try {
            uri = URI.create(baseUrl + "/chat/completions");
            if (uri.getScheme() == null || uri.getHost() == null) {
                throw unavailableException();
            }
        } catch (IllegalArgumentException ex) {
            throw unavailableException();
        }

        String apiKey = properties.apiKey() == null ? "" : properties.apiKey();
        return HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(properties.timeoutSeconds()))
                .header("Authorization", "Bearer " + apiKey)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                .build();
    }

    private HttpResponse<String> sendOnce(HttpRequest request) {
        try {
            return httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw unavailableException();
        } catch (IOException | IllegalArgumentException ex) {
            log.warn("Không gọi được dịch vụ LLM: {}", ex.getClass().getSimpleName());
            throw unavailableException();
        }
    }

    private void sleepForRateLimit(Optional<String> retryAfterHeader) {
        long waitMs = computeRetryAfterMillis(retryAfterHeader);
        if (waitMs <= 0L) {
            return;
        }
        try {
            Thread.sleep(waitMs);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw unavailableException();
        }
    }

    static long computeRetryAfterMillis(Optional<String> retryAfterHeader) {
        if (retryAfterHeader.isEmpty() || retryAfterHeader.get().isBlank()) {
            return DEFAULT_RETRY_AFTER_MS;
        }
        try {
            double seconds = Double.parseDouble(retryAfterHeader.get().trim());
            if (Double.isNaN(seconds) || Double.isInfinite(seconds)) {
                return DEFAULT_RETRY_AFTER_MS;
            }
            long ms = Math.round(seconds * 1000.0);
            return Math.min(MAX_RETRY_AFTER_MS, Math.max(0L, ms));
        } catch (NumberFormatException ex) {
            return DEFAULT_RETRY_AFTER_MS;
        }
    }

    private String extractAssistantContent(String responseBody) {
        if (responseBody == null || responseBody.isBlank()) {
            throw new InvalidAiOutputException("LLM trả về body rỗng");
        }
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            JsonNode contentNode = root.path("choices").path(0).path("message").path("content");
            if (contentNode.isMissingNode() || !contentNode.isTextual() || contentNode.asText().isBlank()) {
                throw new InvalidAiOutputException("Thiếu choices[0].message.content hợp lệ");
            }
            return contentNode.asText();
        } catch (JsonProcessingException ex) {
            throw new InvalidAiOutputException("Phản hồi tổng của LLM không phải JSON hợp lệ", ex);
        }
    }

    private BusinessException unavailableException() {
        return new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE",
                "Dịch vụ AI tạm thời không phản hồi");
    }
}
