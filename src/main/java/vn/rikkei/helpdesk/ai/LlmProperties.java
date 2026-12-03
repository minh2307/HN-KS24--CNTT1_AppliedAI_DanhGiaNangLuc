package vn.rikkei.helpdesk.ai;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Cấu hình kết nối dịch vụ LLM đọc từ application.properties / biến môi trường. */
@Component
public class LlmProperties {

    private final String baseUrl;
    private final String apiKey;
    private final String model;
    private final int timeoutSeconds;

    public LlmProperties(
            @Value("${llm.base-url}") String baseUrl,
            @Value("${llm.api-key:}") String apiKey,
            @Value("${llm.model}") String model,
            @Value("${llm.timeout-seconds:20}") int timeoutSeconds) {
        this.baseUrl = baseUrl;
        this.apiKey = apiKey;
        this.model = model;
        this.timeoutSeconds = Math.max(1, timeoutSeconds);
    }

    public String baseUrl() {
        return baseUrl;
    }

    public String apiKey() {
        return apiKey;
    }

    public String model() {
        return model;
    }

    public int timeoutSeconds() {
        return timeoutSeconds;
    }
}
