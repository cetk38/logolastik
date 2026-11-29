package app.shop.auth;

import java.time.Clock;
import java.time.Duration;
import java.util.Optional;

import app.shop.common.PhoneNumbers;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Giriş ve parola denemesi sınırı (kaba kuvvete karşı):
 *
 * <ul>
 * <li>Telefon başına: {@code window} içinde {@code phone-max-failures} hatalı giriş olunca telefon
 * {@code lockout} süresince kilitlenir. Kayıtlı olmayan telefon da sayılır; böylece kilit iletisi
 * numaranın kayıtlı olup olmadığını belli etmez.</li>
 * <li>IP başına: {@code window} içinde {@code ip-max-failures} hatalı giriş olunca IP kilitlenir
 * (çok sayıda telefon denenmesine karşı).</li>
 * <li>Parolamı değiştir: kullanıcı başına, şu anki parola {@code phone-max-failures} kez yanlış
 * yazılınca kilitlenir.</li>
 * </ul>
 *
 * <p>Kilitliyken doğru parola da kabul edilmez. Ayarlar {@code app.login-limit.*} (varsayılan:
 * 5 hata, 20 hata, 15 dakika, 15 dakika). Sayaçlar bellektedir (tek sunucu); uygulama yeniden
 * başlayınca sıfırlanır.
 */
@Component
public class LoginAttempts {

    private final AttemptLimiter phones;
    private final AttemptLimiter ips;
    private final AttemptLimiter passwordChanges;
    private volatile Clock clock = Clock.systemUTC();

    LoginAttempts(@Value("${app.login-limit.phone-max-failures:5}") int phoneMaxFailures,
            @Value("${app.login-limit.ip-max-failures:20}") int ipMaxFailures,
            @Value("${app.login-limit.window:15m}") Duration window,
            @Value("${app.login-limit.lockout:15m}") Duration lockout) {
        this.phones = new AttemptLimiter(phoneMaxFailures, window, lockout);
        this.ips = new AttemptLimiter(ipMaxFailures, window, lockout);
        this.passwordChanges = new AttemptLimiter(phoneMaxFailures, window, lockout);
    }

    /** Girişte yazılan telefonun sayaç anahtarı: "0532 ..." ile "532..." aynı sayılır. */
    static Optional<String> phoneKey(String typed) {
        if (typed == null) {
            return Optional.empty();
        }
        Optional<String> mobile = PhoneNumbers.normalizeMobile(typed);
        if (mobile.isPresent()) {
            return mobile;
        }
        String digits = typed.replaceAll("[^0-9]", "");
        return digits.isEmpty() ? Optional.empty() : Optional.of(digits);
    }

    /** Bu telefon ya da IP için giriş şu an engelli mi? */
    public boolean loginLocked(String typedPhone, String ip) {
        Clock now = clock;
        return phoneKey(typedPhone).map(key -> phones.isLocked(key, now)).orElse(false)
                || (ip != null && ips.isLocked(ip, now));
    }

    /**
     * Hatalı girişi sayar.
     *
     * @return bu deneme telefonu ya da IP'yi kilitlediyse {@code true}
     */
    public boolean loginFailed(String typedPhone, String ip) {
        Clock now = clock;
        boolean phoneLocked = phoneKey(typedPhone).map(key -> phones.recordFailure(key, now)).orElse(false);
        boolean ipLocked = ip != null && ips.recordFailure(ip, now);
        return phoneLocked || ipLocked;
    }

    /** Başarılı giriş telefonun sayacını sıfırlar; IP sayacı kalır. */
    public void loginSucceeded(String phone) {
        phoneKey(phone).ifPresent(phones::reset);
    }

    /** Kullanıcının parola değiştirmesi şu an engelli mi? */
    public boolean passwordChangeLocked(long userId) {
        return passwordChanges.isLocked(Long.toString(userId), clock);
    }

    /**
     * Şu anki parolanın yanlış yazılmasını sayar.
     *
     * @return bu deneme kilitlediyse {@code true}
     */
    public boolean passwordChangeFailed(long userId) {
        return passwordChanges.recordFailure(Long.toString(userId), clock);
    }

    public void passwordChangeSucceeded(long userId) {
        passwordChanges.reset(Long.toString(userId));
    }

    /** Testler: saati ilerletmek için. */
    void useClock(Clock clock) {
        this.clock = clock;
    }

    /** Testler: sayaçları sıfırlamak için. */
    void clear() {
        phones.clear();
        ips.clear();
        passwordChanges.clear();
    }

}
