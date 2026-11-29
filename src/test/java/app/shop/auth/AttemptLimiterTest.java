package app.shop.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

/** Sayaç kuralları ve bellek temizliği (Spring olmadan). */
class AttemptLimiterTest {

    private static final Instant START = Instant.parse("2026-11-29T10:00:00Z");

    @Test
    void failedAttempts_lockAtTheLimit_andUnlockAfterTheLockout() {
        AttemptLimiter limiter = new AttemptLimiter(3, Duration.ofMinutes(15), Duration.ofMinutes(10));

        assertThat(fail(limiter, "a", 0)).isFalse();
        assertThat(fail(limiter, "a", 1)).isFalse();
        assertThat(limiter.isLocked("a", at(2))).isFalse();
        assertThat(fail(limiter, "a", 2)).as("üçüncü hata kilitler").isTrue();

        assertThat(limiter.isLocked("a", at(3))).isTrue();
        assertThat(limiter.isLocked("b", at(3))).isFalse();
        assertThat(limiter.tryAcquire("a", at(5))).as("kilitliyken deneme hakkı yok").isFalse();
        assertThat(limiter.isLocked("a", at(11))).isTrue();
        assertThat(limiter.isLocked("a", at(12))).isFalse();
        assertThat(limiter.tryAcquire("a", at(12))).isTrue();
    }

    @Test
    void attemptsOutsideTheWindow_areForgotten_andResetClears() {
        AttemptLimiter limiter = new AttemptLimiter(3, Duration.ofMinutes(15), Duration.ofMinutes(10));
        fail(limiter, "a", 0);
        fail(limiter, "a", 1);

        assertThat(fail(limiter, "a", 15)).as("ilk hata pencere dışında").isFalse();
        assertThat(fail(limiter, "a", 15)).isTrue();

        limiter.reset("a");
        assertThat(limiter.isLocked("a", at(18))).isFalse();
    }

    @Test
    void successfulAttempt_givesItsSlotBack() {
        AttemptLimiter limiter = new AttemptLimiter(3, Duration.ofMinutes(15), Duration.ofMinutes(10));
        fail(limiter, "ip", 0);
        fail(limiter, "ip", 0);
        for (int i = 0; i < 10; i++) {
            assertThat(limiter.tryAcquire("ip", at(1))).isTrue();
            limiter.release("ip");
        }

        assertThat(fail(limiter, "ip", 2)).as("başarılı denemeler sayılmadı; üçüncü hata kilitler").isTrue();
    }

    /**
     * Hak parola denetlenmeden önce ayrılır: aynı anda gelen çok sayıda deneme de sınırı aşamaz
     * (önce denetleyip sonra saymak, eşzamanlı istekleri birlikte geçirirdi).
     */
    @Test
    void concurrentAttempts_cannotExceedTheLimit() throws Exception {
        AttemptLimiter limiter = new AttemptLimiter(5, Duration.ofMinutes(15), Duration.ofMinutes(15));
        AtomicInteger allowed = new AtomicInteger();
        ExecutorService executor = Executors.newFixedThreadPool(16);
        CountDownLatch start = new CountDownLatch(1);
        for (int i = 0; i < 200; i++) {
            executor.submit(() -> {
                start.await();
                if (limiter.tryAcquire("hedef", at(0))) {
                    allowed.incrementAndGet();
                }
                return null;
            });
        }
        start.countDown();
        executor.shutdown();
        assertThat(executor.awaitTermination(30, TimeUnit.SECONDS)).isTrue();

        assertThat(allowed).hasValue(5);
        assertThat(limiter.isLocked("hedef", at(0))).isTrue();
    }

    @Test
    void oldEntries_areRemoved_soMemoryDoesNotGrow() {
        AttemptLimiter limiter = new AttemptLimiter(5, Duration.ofMinutes(15), Duration.ofMinutes(15));
        for (int i = 0; i < 300; i++) {
            fail(limiter, "eski-" + i, 0);
        }
        assertThat(limiter.size()).isEqualTo(300);

        for (int i = 0; i < 300; i++) {
            fail(limiter, "yeni-" + i, 60);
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
    void phoneKey_treatsSpellingsAlike_andIgnoresWhatCannotBeAPhone() {
        assertThat(LoginAttempts.phoneKey("0532 111 22 33")).contains("5321112233");
        assertThat(LoginAttempts.phoneKey("+90 532 111 22 33")).contains("5321112233");
        assertThat(LoginAttempts.phoneKey("5321112233")).contains("5321112233");
        // Cep telefonu olamayan girdi sayaca girmez (hesap olamaz; sayaç da şişmez).
        assertThat(LoginAttempts.phoneKey("12-34")).isEmpty();
        assertThat(LoginAttempts.phoneKey("1".repeat(100_000))).isEmpty();
        assertThat(LoginAttempts.phoneKey("telefon değil")).isEmpty();
        assertThat(LoginAttempts.phoneKey(null)).isEmpty();
    }

    @Test
    void ipKey_groupsIpv6ByPrefix() {
        assertThat(LoginAttempts.ipKey("203.0.113.7")).isEqualTo("203.0.113.7");
        assertThat(LoginAttempts.ipKey("2001:db8:1:2:aaaa::1")).isEqualTo(LoginAttempts.ipKey("2001:db8:1:2:bbbb::9"));
        assertThat(LoginAttempts.ipKey("2001:db8:1:2::1")).isNotEqualTo(LoginAttempts.ipKey("2001:db8:1:3::1"));
        assertThat(LoginAttempts.ipKey(null)).isNull();
    }

    /** Bir denemeyi ayırır ve başarısız sayar (girişte olan budur). */
    private static boolean fail(AttemptLimiter limiter, String key, int minute) {
        if (!limiter.tryAcquire(key, at(minute))) {
            return false;
        }
        return limiter.failed(key, at(minute));
    }

    private static Clock at(int minutes) {
        return Clock.fixed(START.plus(Duration.ofMinutes(minutes)), ZoneOffset.UTC);
    }

}
