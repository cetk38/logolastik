package app.shop.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Bir anahtar (telefon, IP, kullanıcı) için deneme hakkı: {@code window} içinde en çok
 * {@code maxAttempts} deneme yapılır; bunlar başarısız olunca anahtar {@code lockout} süresince
 * kilitlenir.
 *
 * <p>Deneme, parola denetlenmeden ÖNCE ayrılır ({@link #tryAcquire}); böylece aynı anda gönderilen
 * istekler de sınırı aşamaz. Başarılı deneme hakkını geri verir ({@link #release}) ya da sayacı
 * sıfırlar ({@link #reset}). Sayaçlar bellektedir; uygulama yeniden başlayınca sıfırlanır. Kayıt
 * sayısının üst sınırı vardır (bellek şişirmeye karşı).
 */
final class AttemptLimiter {

    private static final Logger LOG = LoggerFactory.getLogger(AttemptLimiter.class);

    /** Eski kayıtlar her çağrıda değil, bu kadar çağrıda bir silinir. */
    private static final int CLEANUP_EVERY = 256;

    /** En çok bu kadar anahtar izlenir; dolarsa yeni anahtar izlenmez (kilit değil, sayım bırakılır). */
    static final int MAX_ENTRIES = 100_000;

    private final int maxAttempts;
    private final Duration window;
    private final Duration lockout;
    private final ConcurrentHashMap<String, Entry> entries = new ConcurrentHashMap<>();
    private final AtomicInteger calls = new AtomicInteger();

    AttemptLimiter(int maxAttempts, Duration window, Duration lockout) {
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts en az 1 olmalı");
        }
        this.maxAttempts = maxAttempts;
        this.window = window;
        this.lockout = lockout;
    }

    boolean isLocked(String key, Clock clock) {
        Entry entry = entries.get(key);
        return entry != null && entry.lockedAt(clock.instant());
    }

    /**
     * Bir deneme hakkı ayırır.
     *
     * @return deneme yapılabilirse {@code true}; anahtar kilitliyse ya da pencerede hak kalmadıysa
     *         {@code false} (hak kalmadıysa anahtar kilitlenir)
     */
    boolean tryAcquire(String key, Clock clock) {
        Instant now = clock.instant();
        maybeCleanUp(now);
        Entry entry = entries.get(key);
        if (entry == null) {
            if (entries.size() >= MAX_ENTRIES) {
                cleanUp(now);
                if (entries.size() >= MAX_ENTRIES) {
                    LOG.warn("Deneme sayacı dolu ({} anahtar); yeni anahtar izlenmiyor", MAX_ENTRIES);
                    return true;
                }
            }
            entry = entries.computeIfAbsent(key, k -> new Entry());
        }
        return entry.acquire(now, maxAttempts, window, lockout);
    }

    /**
     * Ayrılan denemenin başarısız olduğunu bildirir.
     *
     * @return bu başarısızlık anahtarı kilitlediyse {@code true}
     */
    boolean failed(String key, Clock clock) {
        Entry entry = entries.get(key);
        return entry != null && entry.fail(clock.instant(), maxAttempts, window, lockout);
    }

    /** Başarılı denemenin ayrılan hakkını geri verir (sayaç sıfırlanmaz). */
    void release(String key) {
        Entry entry = entries.get(key);
        if (entry != null) {
            entry.release();
        }
    }

    /** Sayacı sıfırlar (ör. başarılı girişte telefonun sayacı). */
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

    private void maybeCleanUp(Instant now) {
        if (calls.incrementAndGet() % CLEANUP_EVERY == 0) {
            cleanUp(now);
        }
    }

    /** Kilidi bitmiş ve son denemesi pencere dışında kalmış kayıtları siler. */
    private void cleanUp(Instant now) {
        entries.entrySet().removeIf(item -> item.getValue().stale(now, window));
    }

    /** Bir anahtarın pencere içindeki deneme zamanları ve kilit bitişi. */
    private static final class Entry {

        private final Deque<Instant> attempts = new ArrayDeque<>();
        private Instant lockedUntil;

        synchronized boolean lockedAt(Instant now) {
            return lockedUntil != null && now.isBefore(lockedUntil);
        }

        synchronized boolean acquire(Instant now, int maxAttempts, Duration window, Duration lockout) {
            if (lockedAt(now)) {
                return false;
            }
            forgetOld(now, window);
            if (attempts.size() >= maxAttempts) {
                lock(now, lockout);
                return false;
            }
            attempts.addLast(now);
            return true;
        }

        synchronized boolean fail(Instant now, int maxAttempts, Duration window, Duration lockout) {
            if (lockedAt(now)) {
                return false;
            }
            forgetOld(now, window);
            if (attempts.size() >= maxAttempts) {
                lock(now, lockout);
                return true;
            }
            return false;
        }

        synchronized void release() {
            attempts.pollLast();
        }

        synchronized boolean stale(Instant now, Duration window) {
            boolean recent = !attempts.isEmpty() && attempts.peekLast().isAfter(now.minus(window));
            return !lockedAt(now) && !recent;
        }

        private void forgetOld(Instant now, Duration window) {
            Instant windowStart = now.minus(window);
            while (!attempts.isEmpty() && !attempts.peekFirst().isAfter(windowStart)) {
                attempts.removeFirst();
            }
        }

        private void lock(Instant now, Duration lockout) {
            attempts.clear();
            lockedUntil = now.plus(lockout);
        }

    }

}
