package app.shop.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Bir anahtar (telefon, IP, kullanıcı) için hatalı denemeleri sayar: {@code window} içinde
 * {@code maxFailures} hata olunca anahtar {@code lockout} süresince kilitlenir. Kilitliyken
 * gelen deneme sayılmaz (zaten reddedilir). Sayaçlar bellektedir; uygulama yeniden başlayınca
 * sıfırlanır.
 */
final class AttemptLimiter {

    /** Eski kayıtlar her çağrıda değil, bu kadar çağrıda bir silinir. */
    private static final int CLEANUP_EVERY = 256;

    private final int maxFailures;
    private final Duration window;
    private final Duration lockout;
    private final ConcurrentHashMap<String, Entry> entries = new ConcurrentHashMap<>();
    private final AtomicInteger calls = new AtomicInteger();

    AttemptLimiter(int maxFailures, Duration window, Duration lockout) {
        if (maxFailures < 1) {
            throw new IllegalArgumentException("maxFailures en az 1 olmalı");
        }
        this.maxFailures = maxFailures;
        this.window = window;
        this.lockout = lockout;
    }

    boolean isLocked(String key, Clock clock) {
        Entry entry = entries.get(key);
        return entry != null && entry.lockedAt(clock.instant());
    }

    /**
     * Hatalı denemeyi sayar.
     *
     * @return bu deneme anahtarı kilitlediyse {@code true}
     */
    boolean recordFailure(String key, Clock clock) {
        Instant now = clock.instant();
        boolean[] lockedNow = new boolean[1];
        entries.compute(key, (k, entry) -> {
            Entry current = entry == null ? new Entry() : entry;
            lockedNow[0] = current.fail(now, maxFailures, window, lockout);
            return current;
        });
        if (calls.incrementAndGet() % CLEANUP_EVERY == 0) {
            cleanUp(now);
        }
        return lockedNow[0];
    }

    void reset(String key) {
        entries.remove(key);
    }

    void clear() {
        entries.clear();
    }

    /** Kayıt sayısı (testler: temizliğin işlediğini görmek için). */
    int size() {
        return entries.size();
    }

    /** Kilidi bitmiş ve son hatası pencere dışında kalmış kayıtları siler (bellek şişmesin). */
    private void cleanUp(Instant now) {
        entries.entrySet().removeIf(item -> item.getValue().stale(now, window));
    }

    /** Bir anahtarın pencere içindeki hata zamanları ve kilit bitişi. */
    private static final class Entry {

        private final Deque<Instant> failures = new ArrayDeque<>();
        private Instant lockedUntil;

        synchronized boolean lockedAt(Instant now) {
            return lockedUntil != null && now.isBefore(lockedUntil);
        }

        synchronized boolean fail(Instant now, int maxFailures, Duration window, Duration lockout) {
            if (lockedAt(now)) {
                return false;
            }
            Instant windowStart = now.minus(window);
            while (!failures.isEmpty() && !failures.peekFirst().isAfter(windowStart)) {
                failures.removeFirst();
            }
            failures.addLast(now);
            if (failures.size() >= maxFailures) {
                failures.clear();
                lockedUntil = now.plus(lockout);
                return true;
            }
            return false;
        }

        synchronized boolean stale(Instant now, Duration window) {
            boolean recent = !failures.isEmpty() && failures.peekLast().isAfter(now.minus(window));
            return !lockedAt(now) && !recent;
        }

    }

}
