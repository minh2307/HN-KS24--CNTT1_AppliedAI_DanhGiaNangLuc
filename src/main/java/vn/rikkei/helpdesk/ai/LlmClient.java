package vn.rikkei.helpdesk.ai;

/** Cổng giao tiếp với dịch vụ mô hình ngôn ngữ lớn (LLM). */
public interface LlmClient {

    /**
     * Gửi tin nhắn system và user tới LLM và trả về chuỗi content thô ở choices[0].message.content.
     */
    String chatCompletion(String systemPrompt, String userPrompt);
}
