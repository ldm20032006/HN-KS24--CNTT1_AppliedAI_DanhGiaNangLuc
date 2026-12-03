package vn.rikkei.helpdesk.ai;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/** Cache kết quả triage thành công trong 10 phút theo (subject, body) đã trim và không phân biệt hoa thường. */
@Component
public class TriageCache {

    static final Duration TTL = Duration.ofMinutes(10);

    private record CacheKey(String subject, String body) {
    }

    private record CacheEntry(TriageResponse response, Instant expiresAt) {
    }

    private final Clock clock;
    private final ConcurrentHashMap<CacheKey, CacheEntry> store = new ConcurrentHashMap<>();

    public TriageCache(Clock clock) {
        this.clock = clock;
    }

    public Optional<TriageResponse> get(String subject, String body) {
        CacheKey key = toKey(subject, body);
        CacheEntry entry = store.get(key);
        if (entry == null) {
            return Optional.empty();
        }
        if (!clock.instant().isBefore(entry.expiresAt())) {
            store.remove(key, entry);
            return Optional.empty();
        }
        return Optional.of(entry.response());
    }

    public void put(String subject, String body, TriageResponse response) {
        if (response == null) {
            return;
        }
        CacheKey key = toKey(subject, body);
        store.put(key, new CacheEntry(response, clock.instant().plus(TTL)));
    }

    private static CacheKey toKey(String subject, String body) {
        return new CacheKey(normalize(subject), normalize(body));
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}
