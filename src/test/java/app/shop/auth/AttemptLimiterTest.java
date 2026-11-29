package app.shop.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

/** Sayaç kuralları ve bellek temizliği (Spring olmadan). */
class AttemptLimiterTest {

    private static final Instant START = Instant.parse("2026-11-29T10:00:00Z");

    @Test
    void locksAtTheLimit_andUnlocksAfterTheLockout() {
        AttemptLimiter limiter = new AttemptLimiter(3, Duration.ofMinutes(15), Duration.ofMinutes(10));

        assertThat(limiter.recordFailure("a", at(0))).isFalse();
        assertThat(limiter.recordFailure("a", at(1))).isFalse();
        assertThat(limiter.isLocked("a", at(2))).isFalse();
        assertThat(limiter.recordFailure("a", at(2))).isTrue();

        assertThat(limiter.isLocked("a", at(3))).isTrue();
        assertThat(limiter.isLocked("b", at(3))).isFalse();
        // Kilitliyken gelen deneme sayılmaz ve kilidi uzatmaz.
        assertThat(limiter.recordFailure("a", at(5))).isFalse();
        assertThat(limiter.isLocked("a", at(11))).isTrue();
        assertThat(limiter.isLocked("a", at(12))).isFalse();
        // Kilit bitince sayaç baştan başlar.
        assertThat(limiter.recordFailure("a", at(12))).isFalse();
    }

    @Test
    void failuresOutsideTheWindow_areForgotten_andResetClears() {
        AttemptLimiter limiter = new AttemptLimiter(3, Duration.ofMinutes(15), Duration.ofMinutes(10));
        limiter.recordFailure("a", at(0));
        limiter.recordFailure("a", at(1));

        // 15. dakikada ilk hata (0. dakika) pencere dışında kalır: sayaçta 1. dakikadaki ve yenisi var.
        assertThat(limiter.recordFailure("a", at(15))).as("ilk hata pencere dışında").isFalse();
        assertThat(limiter.recordFailure("a", at(15))).isTrue();

        limiter.reset("a");
        assertThat(limiter.isLocked("a", at(18))).isFalse();
    }

    @Test
    void oldEntries_areRemoved_soMemoryDoesNotGrow() {
        AttemptLimiter limiter = new AttemptLimiter(5, Duration.ofMinutes(15), Duration.ofMinutes(15));
        for (int i = 0; i < 300; i++) {
            limiter.recordFailure("eski-" + i, at(0));
        }
        assertThat(limiter.size()).isEqualTo(300);

        // Pencere geçtikten sonraki denemeler ara ara temizlik yapar.
        for (int i = 0; i < 300; i++) {
            limiter.recordFailure("yeni-" + i, at(60));
        }
        assertThat(limiter.size()).isLessThan(600);
        assertThat(limiter.isLocked("eski-1", at(60))).isFalse();
    }

    @Test
    void limitMustBePositive() {
        assertThatThrownBy(() -> new AttemptLimiter(0, Duration.ofMinutes(1), Duration.ofMinutes(1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void phoneKey_treatsSpellingsAlike() {
        assertThat(LoginAttempts.phoneKey("0532 111 22 33")).contains("5321112233");
        assertThat(LoginAttempts.phoneKey("+90 532 111 22 33")).contains("5321112233");
        assertThat(LoginAttempts.phoneKey("5321112233")).contains("5321112233");
        assertThat(LoginAttempts.phoneKey("12-34")).contains("1234");
        assertThat(LoginAttempts.phoneKey("telefon değil")).isEmpty();
        assertThat(LoginAttempts.phoneKey(null)).isEmpty();
    }

    private static Clock at(int minutes) {
        return Clock.fixed(START.plus(Duration.ofMinutes(minutes)), ZoneOffset.UTC);
    }

}
