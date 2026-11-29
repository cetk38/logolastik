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
 * <li>Telefon başına: {@code window} içinde {@code phone-max-failures} başarısız giriş olunca
 * telefon {@code lockout} süresince kilitlenir. Kayıtlı olmayan (ama geçerli biçimde) telefon da
 * sayılır; böylece kilit iletisi numaranın kayıtlı olup olmadığını belli etmez. Geçerli bir cep
 * telefonu biçiminde olmayan girdi telefon olarak sayılmaz (böyle bir hesap olamaz; sayaç da
 * şişmez), IP sınırına girer.</li>
 * <li>IP başına: {@code window} içinde {@code ip-max-failures} başarısız giriş olunca IP kilitlenir
 * (çok sayıda telefon denenmesine karşı). IPv6'da /64 öneki sayılır.</li>
 * <li>Parolamı değiştir: kullanıcı başına, şu anki parola {@code phone-max-failures} kez yanlış
 * yazılınca kilitlenir.</li>
 * </ul>
 *
 * <p>Her deneme parola denetlenmeden önce ayrılır; kilitliyken doğru parola da denenmez. Denetim
 * kimlik doğrulamanın içindedir ({@link LimitedAuthenticationProvider}), adrese bağlı değildir.
 * Ayarlar {@code app.login-limit.*}. Sayaçlar bellektedir (tek sunucu).
 */
@Component
public class LoginAttempts {

    private final AttemptLimiter phones;
    private final AttemptLimiter ips;
    private final AttemptLimiter passwordChanges;
    private final Duration lockout;
    private volatile Clock clock = Clock.systemUTC();

    LoginAttempts(@Value("${app.login-limit.phone-max-failures:5}") int phoneMaxFailures,
            @Value("${app.login-limit.ip-max-failures:20}") int ipMaxFailures,
            @Value("${app.login-limit.window:15m}") Duration window,
            @Value("${app.login-limit.lockout:15m}") Duration lockout) {
        this.phones = new AttemptLimiter(phoneMaxFailures, window, lockout);
        this.ips = new AttemptLimiter(ipMaxFailures, window, lockout);
        this.passwordChanges = new AttemptLimiter(phoneMaxFailures, window, lockout);
        this.lockout = lockout;
    }

    /** Kilit süresi, dakika (iletilerde gösterilir). */
    public long lockoutMinutes() {
        return Math.max(1, lockout.toMinutes());
    }

    /** Girişte yazılan telefonun sayaç anahtarı: "0532 ..." ile "532..." aynı sayılır; geçersizse boş. */
    static Optional<String> phoneKey(String typed) {
        return PhoneNumbers.normalizeMobile(typed);
    }

    /** IP'nin sayaç anahtarı: IPv6'da /64 öneki (bir hat genellikle bütün öneki kullanır). */
    static String ipKey(String ip) {
        if (ip == null || ip.indexOf(':') < 0) {
            return ip;
        }
        String[] groups = ip.split(":", -1);
        StringBuilder prefix = new StringBuilder();
        for (int i = 0; i < Math.min(4, groups.length); i++) {
            prefix.append(groups[i]).append(':');
        }
        return prefix.append(":/64").toString();
    }

    /**
     * Giriş denemesi hakkı ayırır.
     *
     * @return deneme yapılabilirse {@code true}; telefon ya da IP kilitliyse {@code false}
     */
    public boolean tryLogin(String typedPhone, String ip) {
        Clock now = clock;
        String ipKey = ipKey(ip);
        if (ipKey != null && !ips.tryAcquire(ipKey, now)) {
            return false;
        }
        Optional<String> phone = phoneKey(typedPhone);
        if (phone.isPresent() && !phones.tryAcquire(phone.get(), now)) {
            // Telefon kilitli: parola denenmeyecek, IP hakkı geri verilir.
            if (ipKey != null) {
                ips.release(ipKey);
            }
            return false;
        }
        return true;
    }

    /**
     * Ayrılan giriş denemesinin başarısız olduğunu bildirir.
     *
     * @return bu deneme telefonu ya da IP'yi kilitlediyse {@code true}
     */
    public boolean loginFailed(String typedPhone, String ip) {
        Clock now = clock;
        boolean phoneLocked = phoneKey(typedPhone).map(key -> phones.failed(key, now)).orElse(false);
        String ipKey = ipKey(ip);
        boolean ipLocked = ipKey != null && ips.failed(ipKey, now);
        return phoneLocked || ipLocked;
    }

    /** Başarılı giriş: telefonun sayacı sıfırlanır, IP'nin ayrılan hakkı geri verilir. */
    public void loginSucceeded(String typedPhone, String ip) {
        phoneKey(typedPhone).ifPresent(phones::reset);
        String ipKey = ipKey(ip);
        if (ipKey != null) {
            ips.release(ipKey);
        }
    }

    /**
     * Parola değiştirmede şu anki parola denemesi hakkı ayırır.
     *
     * @return deneme yapılabilirse {@code true}; kilitliyse {@code false}
     */
    public boolean tryPasswordChange(long userId) {
        return passwordChanges.tryAcquire(Long.toString(userId), clock);
    }

    /**
     * Şu anki parolanın yanlış yazıldığını bildirir.
     *
     * @return bu deneme kilitlediyse {@code true}
     */
    public boolean passwordChangeFailed(long userId) {
        return passwordChanges.failed(Long.toString(userId), clock);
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
