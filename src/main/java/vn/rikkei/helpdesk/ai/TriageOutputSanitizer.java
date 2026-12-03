package vn.rikkei.helpdesk.ai;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;
import vn.rikkei.helpdesk.article.Article;

/** Hàm thuần kiểm tra và làm sạch đầu ra JSON từ mô hình LLM. */
@Component
public class TriageOutputSanitizer {

    private static final Set<String> ALLOWED_CATEGORIES = Set.of("ACCOUNT", "BILLING", "TECHNICAL", "SHIPPING");
    private static final Set<String> ALLOWED_PRIORITIES = Set.of("LOW", "MEDIUM", "HIGH", "URGENT");
    private static final int MAX_ARTICLES = 3;
    private static final int MAX_REPLY_DRAFT_LENGTH = 1000;

    private final ObjectReader strictReader;

    public TriageOutputSanitizer(ObjectMapper objectMapper) {
        this.strictReader = objectMapper.reader(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    public TriageResponse sanitize(String rawContent, Map<Long, Article> articlesById, String model) {
        JsonNode root = parseJsonObject(rawContent);

        String category = sanitizeAllowedEnum(root.get("category"), ALLOWED_CATEGORIES);
        String priority = sanitizeAllowedEnum(root.get("priority"), ALLOWED_PRIORITIES);
        boolean needsReview = (category == null || priority == null);
        List<TriageResponse.SuggestedArticle> articles = sanitizeArticles(root.get("articleIds"), articlesById);
        String replyDraft = sanitizeReplyDraft(root.get("replyDraft"));

        return new TriageResponse(category, priority, articles, replyDraft, needsReview, model);
    }

    JsonNode parseJsonObject(String rawContent) {
        if (rawContent == null || rawContent.isBlank()) {
            throw new BadAiOutputException("Nội dung phản hồi LLM rỗng");
        }

        String trimmed = rawContent.trim();
        JsonNode direct = tryParse(trimmed);
        if (direct != null) {
            if (direct.isObject()) {
                return direct;
            }
            throw new BadAiOutputException("JSON từ LLM không phải object");
        }

        String unfenced = stripCodeFence(trimmed);
        if (!unfenced.equals(trimmed)) {
            JsonNode fencedNode = tryParse(unfenced);
            if (fencedNode != null) {
                if (fencedNode.isObject()) {
                    return fencedNode;
                }
                throw new BadAiOutputException("JSON trong khối markdown không phải object");
            }
        }

        int firstBrace = unfenced.indexOf('{');
        int lastBrace = unfenced.lastIndexOf('}');
        if (firstBrace < 0 || lastBrace < firstBrace) {
            throw new BadAiOutputException("Không tìm thấy JSON object trong phản hồi LLM");
        }

        String candidate = unfenced.substring(firstBrace, lastBrace + 1);
        JsonNode extracted = tryParse(candidate);
        if (extracted == null || !extracted.isObject()) {
            throw new BadAiOutputException("Không đọc được JSON object hợp lệ từ phản hồi LLM");
        }
        return extracted;
    }

    private static String stripCodeFence(String text) {
        if (!text.startsWith("```") || !text.endsWith("```") || text.length() < 6) {
            return text;
        }
        int firstNewline = text.indexOf('\n');
        if (firstNewline < 0 || firstNewline >= text.length() - 3) {
            return text;
        }
        return text.substring(firstNewline + 1, text.length() - 3).trim();
    }

    private JsonNode tryParse(String text) {
        try {
            return strictReader.readTree(text);
        } catch (JsonProcessingException ex) {
            return null;
        }
    }

    private static String sanitizeAllowedEnum(JsonNode node, Set<String> allowed) {
        if (node == null || !node.isTextual()) {
            return null;
        }
        String normalized = node.asText().trim().toUpperCase(Locale.ROOT);
        return allowed.contains(normalized) ? normalized : null;
    }

    private static List<TriageResponse.SuggestedArticle> sanitizeArticles(
            JsonNode idsNode, Map<Long, Article> articlesById) {
        if (idsNode == null || !idsNode.isArray() || articlesById == null || articlesById.isEmpty()) {
            return List.of();
        }
        List<TriageResponse.SuggestedArticle> result = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (JsonNode item : idsNode) {
            Long id = parseArticleId(item);
            if (id == null) {
                continue;
            }
            Article article = articlesById.get(id);
            if (article != null && seen.add(id)) {
                result.add(new TriageResponse.SuggestedArticle(article.getId(), article.getTitle()));
                if (result.size() >= MAX_ARTICLES) {
                    break;
                }
            }
        }
        return result;
    }

    private static Long parseArticleId(JsonNode item) {
        if (item == null || item.isNull()) {
            return null;
        }
        if (item.isIntegralNumber() && item.canConvertToLong()) {
            return item.longValue();
        }
        if (item.isTextual()) {
            String text = item.asText().trim();
            if (text.isEmpty()) {
                return null;
            }
            try {
                return Long.parseLong(text);
            } catch (NumberFormatException ex) {
                return null;
            }
        }
        return null;
    }

    private static String sanitizeReplyDraft(JsonNode node) {
        if (node == null || !node.isTextual()) {
            return "";
        }
        String trimmed = node.asText().trim();
        if (trimmed.length() > MAX_REPLY_DRAFT_LENGTH) {
            return trimmed.substring(0, MAX_REPLY_DRAFT_LENGTH);
        }
        return trimmed;
    }
}
