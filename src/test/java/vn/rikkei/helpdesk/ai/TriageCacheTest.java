package vn.rikkei.helpdesk.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

class TriageCacheTest {

    private static final class MutableClock extends Clock {
        private Instant current;

        MutableClock(Instant start) {
            this.current = start;
        }

        void advance(Duration delta) {
            this.current = this.current.plus(delta);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }
    }

    @Test
    void cacheKhongPhanBietHoaThuongTrimVaHetHanSau10Phut() {
        MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        TriageCache cache = new TriageCache(clock);
        TriageResponse sample = new TriageResponse("ACCOUNT", "HIGH", List.of(), "Xin chào", false, "model-x");

        cache.put("  Quên Mật Khẩu ", "  Tôi không vào được tài khoản  ", sample);

        // Trước 10 phút vẫn trúng cache dù khác chữ hoa/thường và khoảng trắng đầu cuối
        clock.advance(Duration.ofMinutes(9).plusSeconds(59));
        assertThat(cache.get("quên mật khẩu", "TÔI KHÔNG VÀO ĐƯỢC TÀI KHOẢN")).contains(sample);
        assertThat(cache.get("Khác tiêu đề", "TÔI KHÔNG VÀO ĐƯỢC TÀI KHOẢN")).isEmpty();

        // Đủ 10 phút -> hết hạn
        clock.advance(Duration.ofSeconds(1));
        assertThat(cache.get("quên mật khẩu", "tôi không vào được tài khoản")).isEmpty();
    }
}
