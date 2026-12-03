package vn.rikkei.helpdesk.ai;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/** Bộ nhớ đệm 10 phút cho kết quả /api/ai/triage theo subject và body đã chuẩn hoá. */
@Component
public class TriageCache {

    private static final Duration TTL = Duration.ofMinutes(10);
    private static final int CLEANUP_THRESHOLD = 256;

    private record CacheKey(String subject, String body) {
    }

    private record CachedEntry(TriageResponse response, Instant expiresAt) {
    }

    private final Map<CacheKey, CachedEntry> store = new ConcurrentHashMap<>();

    public TriageResponse get(String subject, String body) {
        CacheKey key = toKey(subject, body);
        CachedEntry entry = store.get(key);
        if (entry == null) {
            return null;
        }
        if (!Instant.now().isBefore(entry.expiresAt())) {
            store.remove(key, entry);
            return null;
        }
        return entry.response();
    }

    public void put(String subject, String body, TriageResponse response) {
        Instant now = Instant.now();
        if (store.size() >= CLEANUP_THRESHOLD) {
            store.entrySet().removeIf(e -> !now.isBefore(e.getValue().expiresAt()));
        }
        store.put(toKey(subject, body), new CachedEntry(response, now.plus(TTL)));
    }

    private CacheKey toKey(String subject, String body) {
        String normSubject = subject == null ? "" : subject.trim().toLowerCase(Locale.ROOT);
        String normBody = body == null ? "" : body.trim().toLowerCase(Locale.ROOT);
        return new CacheKey(normSubject, normBody);
    }
}
