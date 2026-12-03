package vn.rikkei.helpdesk.ai;

import java.util.List;

/** Kết quả gợi ý phân loại và nháp trả lời đã được làm sạch của API /api/ai/triage. */
public record TriageResponse(
        String category,
        String priority,
        List<ArticleSuggestion> articles,
        String replyDraft,
        boolean needsReview,
        String model) {

    public record ArticleSuggestion(Long id, String title) {
    }
}
