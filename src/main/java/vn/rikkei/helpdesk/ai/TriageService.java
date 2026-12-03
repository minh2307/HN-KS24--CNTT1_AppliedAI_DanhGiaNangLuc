package vn.rikkei.helpdesk.ai;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.rikkei.helpdesk.article.Article;
import vn.rikkei.helpdesk.article.ArticleRepository;
import vn.rikkei.helpdesk.common.BusinessException;

/** Điều phối luồng gợi ý phân loại ticket bằng LLM kèm retry, kiểm tra đầu ra và cache. */
@Service
public class TriageService {

    private static final int MAX_FORMAT_ATTEMPTS = 2;

    private final ArticleRepository articleRepository;
    private final LlmProperties llmProperties;
    private final LlmClient llmClient;
    private final TriagePromptBuilder promptBuilder;
    private final TriageOutputParser outputParser;
    private final TriageCache triageCache;

    public TriageService(
            ArticleRepository articleRepository,
            LlmProperties llmProperties,
            LlmClient llmClient,
            TriagePromptBuilder promptBuilder,
            TriageOutputParser outputParser,
            TriageCache triageCache) {
        this.articleRepository = articleRepository;
        this.llmProperties = llmProperties;
        this.llmClient = llmClient;
        this.promptBuilder = promptBuilder;
        this.outputParser = outputParser;
        this.triageCache = triageCache;
    }

    @Transactional(readOnly = true)
    public TriageResponse triage(TriageRequest request) {
        TriageResponse cached = triageCache.get(request.subject(), request.body());
        if (cached != null) {
            return cached;
        }

        List<Article> articles = articleRepository.findAllByOrderByIdAsc();
        String systemPrompt = promptBuilder.buildSystemPrompt(articles);
        String userPrompt = promptBuilder.buildUserPrompt(request.subject().trim(), request.body().trim());

        InvalidAiOutputException lastParseFailure = null;
        for (int attempt = 1; attempt <= MAX_FORMAT_ATTEMPTS; attempt++) {
            String rawContent = llmClient.chatCompletion(systemPrompt, userPrompt);
            try {
                TriageResponse sanitized = outputParser.parseAndSanitize(rawContent, articles, llmProperties.model());
                triageCache.put(request.subject(), request.body(), sanitized);
                return sanitized;
            } catch (InvalidAiOutputException ex) {
                lastParseFailure = ex;
            }
        }

        throw new BusinessException(HttpStatus.BAD_GATEWAY, "AI_BAD_OUTPUT",
                lastParseFailure != null ? lastParseFailure.getMessage() : "AI trả kết quả không hợp lệ");
    }
}
