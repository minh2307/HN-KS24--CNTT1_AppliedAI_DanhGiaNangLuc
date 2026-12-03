package vn.rikkei.helpdesk.ai;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import vn.rikkei.helpdesk.article.Article;

/** Đọc, trích xuất JSON và kiểm tra/làm sạch đầu ra từ LLM. */
@Component
public class TriageOutputParser {

    private static final Set<String> VALID_CATEGORIES = Set.of("ACCOUNT", "BILLING", "TECHNICAL", "SHIPPING");
    private static final Set<String> VALID_PRIORITIES = Set.of("LOW", "MEDIUM", "HIGH", "URGENT");
    private static final int MAX_ARTICLES = 3;
    private static final int MAX_REPLY_DRAFT_LENGTH = 1000;
    private static final Pattern MARKDOWN_JSON_FENCE = Pattern.compile("```(?:json)?\\s*([\\s\\S]*?)```", Pattern.CASE_INSENSITIVE);

    private final ObjectMapper objectMapper;

    public TriageOutputParser(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public TriageResponse parseAndSanitize(String rawContent, List<Article> dbArticles, String configuredModel) {
        JsonNode root = extractJsonObject(rawContent);

        String category = normalizeAllowedEnum(root.path("category"), VALID_CATEGORIES);
        String priority = normalizeAllowedEnum(root.path("priority"), VALID_PRIORITIES);
        boolean needsReview = category == null || priority == null;

        List<TriageResponse.ArticleSuggestion> articles = sanitizeArticles(root.path("articleIds"), dbArticles);
        String replyDraft = sanitizeReplyDraft(root.path("replyDraft"));

        return new TriageResponse(category, priority, articles, replyDraft, needsReview, configuredModel);
    }

    JsonNode extractJsonObject(String rawContent) {
        if (rawContent == null || rawContent.isBlank()) {
            throw new InvalidAiOutputException("Nội dung trả về của LLM rỗng");
        }

        String trimmed = rawContent.trim();
        JsonNode direct = tryParseObject(trimmed);
        if (direct != null) {
            return direct;
        }

        Matcher fenceMatcher = MARKDOWN_JSON_FENCE.matcher(trimmed);
        while (fenceMatcher.find()) {
            JsonNode fenced = tryParseObject(fenceMatcher.group(1).trim());
            if (fenced != null) {
                return fenced;
            }
        }

        int firstBrace = trimmed.indexOf('{');
        int lastBrace = trimmed.lastIndexOf('}');
        if (firstBrace >= 0 && lastBrace > firstBrace) {
            JsonNode sliced = tryParseObject(trimmed.substring(firstBrace, lastBrace + 1));
            if (sliced != null) {
                return sliced;
            }
            JsonNode balanced = extractFirstBalancedObject(trimmed, firstBrace);
            if (balanced != null) {
                return balanced;
            }
        }

        throw new InvalidAiOutputException("Không đọc được đối tượng JSON từ phản hồi của LLM");
    }

    private JsonNode extractFirstBalancedObject(String text, int startFrom) {
        for (int i = startFrom; i < text.length(); i++) {
            if (text.charAt(i) != '{') {
                continue;
            }
            int depth = 0;
            boolean inString = false;
            boolean escaped = false;
            for (int j = i; j < text.length(); j++) {
                char c = text.charAt(j);
                if (inString) {
                    if (escaped) {
                        escaped = false;
                    } else if (c == '\\') {
                        escaped = true;
                    } else if (c == '"') {
                        inString = false;
                    }
                    continue;
                }
                if (c == '"') {
                    inString = true;
                } else if (c == '{') {
                    depth++;
                } else if (c == '}') {
                    depth--;
                    if (depth == 0) {
                        JsonNode candidate = tryParseObject(text.substring(i, j + 1));
                        if (candidate != null) {
                            return candidate;
                        }
                        break;
                    }
                }
            }
        }
        return null;
    }

    private JsonNode tryParseObject(String candidate) {
        if (candidate == null || candidate.isBlank()) {
            return null;
        }
        try {
            JsonNode node = objectMapper.readTree(candidate);
            return node != null && node.isObject() ? node : null;
        } catch (JsonProcessingException ex) {
            return null;
        }
    }

    private String normalizeAllowedEnum(JsonNode node, Set<String> allowed) {
        if (!node.isTextual()) {
            return null;
        }
        String normalized = node.asText().trim().toUpperCase(Locale.ROOT);
        return allowed.contains(normalized) ? normalized : null;
    }

    private List<TriageResponse.ArticleSuggestion> sanitizeArticles(JsonNode articleIdsNode, List<Article> dbArticles) {
        if (!articleIdsNode.isArray()) {
            return List.of();
        }
        Map<Long, Article> articleById = dbArticles.stream()
                .collect(Collectors.toMap(Article::getId, Function.identity()));

        List<TriageResponse.ArticleSuggestion> suggestions = new ArrayList<>();
        Set<Long> seenIds = new HashSet<>();
        for (JsonNode item : articleIdsNode) {
            Long id = parseArticleId(item);
            if (id == null || !seenIds.add(id)) {
                continue;
            }
            Article article = articleById.get(id);
            if (article != null) {
                suggestions.add(new TriageResponse.ArticleSuggestion(article.getId(), article.getTitle()));
                if (suggestions.size() >= MAX_ARTICLES) {
                    break;
                }
            }
        }
        return suggestions;
    }

    private Long parseArticleId(JsonNode item) {
        if (item.isIntegralNumber() && item.canConvertToLong()) {
            return item.asLong();
        }
        if (item.isTextual()) {
            String raw = item.asText().trim();
            if (raw.matches("^\\d+$")) {
                try {
                    return Long.parseLong(raw);
                } catch (NumberFormatException ignored) {
                    return null;
                }
            }
        }
        return null;
    }

    private String sanitizeReplyDraft(JsonNode draftNode) {
        if (!draftNode.isTextual()) {
            return "";
        }
        String trimmed = draftNode.asText().trim();
        if (trimmed.length() <= MAX_REPLY_DRAFT_LENGTH) {
            return trimmed;
        }
        return trimmed.substring(0, MAX_REPLY_DRAFT_LENGTH);
    }
}
