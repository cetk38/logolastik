package app.shop.user;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import app.shop.auth.Role;
import app.shop.auth.TemporaryPasswords;
import app.shop.common.NotFoundException;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Kullanıcı hesapları: çalışan ekleme, pasife alma, parola sıfırlama ve kişinin kendi
 * parolasını değiştirmesi. Yeni hesaba ve sıfırlanan hesaba okunaklı bir geçici parola verilir;
 * düz parola yalnızca bir kez döndürülür, saklanmaz.
 *
 * <p>Erişim RLS ile sınırlıdır: dükkân kullanıcısı yalnızca kendi dükkânının hesaplarını,
 * platform yöneticisi bütün hesapları görür. Başka dükkânın hesabı "bulunamadı" sayılır.
 */
@Service
public class UserService {

    /** Giriş telefonunun tüm dükkânlarda benzersizlik kuralı (V1). */
    public static final String PHONE_UNIQUE_CONSTRAINT = "app_user_phone_key";

    public static final int MIN_PASSWORD_LENGTH = 8;

    /** BCrypt en çok 72 bayt kabul eder (Türkçe harfler UTF-8'de 2 bayttır). */
    public static final int MAX_PASSWORD_LENGTH = 72;

    /** Parola BCrypt'in sınırını aşıyor mu (karakter değil bayt sayılır)? */
    public static boolean tooLong(String password) {
        return password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > MAX_PASSWORD_LENGTH;
    }

    private final AppUserRepository users;
    private final PasswordEncoder passwordEncoder;

    UserService(AppUserRepository users, PasswordEncoder passwordEncoder) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
    }

    /** @throws NotFoundException hesap yoksa ya da görülemiyorsa (başka dükkânın) */
    @Transactional(readOnly = true)
    public AppUser get(long id) {
        return users.findById(id).orElseThrow(NotFoundException::new);
    }

    /** Dükkânın hesapları: önce sahip, sonra ada göre. */
    @Transactional(readOnly = true)
    public List<AppUser> listForShop(long tenantId) {
        return users.findByTenantIdOrderByRoleAscFullNameAsc(tenantId);
    }

    /** Bu dükkânda (RLS ile görülebilen) aynı telefonlu hesap; yoksa boş. */
    @Transactional(readOnly = true)
    public java.util.Optional<AppUser> findVisibleByPhone(String phone) {
        return users.findByPhone(phone);
    }

    /** Dükkân başına son giriş (platform yönetimindeki liste için). */
    @Transactional(readOnly = true)
    public Map<Long, Instant> lastLoginPerShop() {
        return users.lastLoginPerTenant().stream()
                .filter(row -> row[1] != null)
                .collect(Collectors.toMap(row -> ((Number) row[0]).longValue(), row -> (Instant) row[1]));
    }

    /**
     * Hesap açar ve geçici parolasını döndürür.
     *
     * @param phone saklama biçiminde cep telefonu (5XXXXXXXXX)
     * @throws org.springframework.dao.DataIntegrityViolationException telefon başka bir hesapta
     *         kullanılıyorsa ({@link #PHONE_UNIQUE_CONSTRAINT}); başka dükkânlar görülemediği için
     *         önceden denetlenemez, veritabanı yakalar
     */
    @Transactional
    public Issued create(long tenantId, String fullName, String phone, Role role) {
        if (role == Role.PLATFORM_ADMIN) {
            throw new IllegalArgumentException("Platform yöneticisi buradan açılmaz");
        }
        String password = TemporaryPasswords.generate();
        AppUser user = users.saveAndFlush(new AppUser(tenantId, fullName, phone, passwordHash(password), role));
        return new Issued(user.getId(), user.getFullName(), user.getPhone(), password);
    }

    /**
     * Çalışanı pasife alır ya da yeniden etkinleştirir. Pasif çalışan giriş yapamaz; açık oturumu
     * bir sonraki isteğinde kapanır.
     *
     * @throws IllegalArgumentException hesap çalışan değilse (sahip kendini ya da başka sahibi pasife alamaz)
     */
    @Transactional
    public void setStaffActive(long userId, boolean active) {
        AppUser user = get(userId);
        requireStaff(user);
        user.setActive(active);
    }

    /**
     * Çalışanın parolasını sıfırlar; yeni geçici parolayı döndürür.
     *
     * @throws IllegalArgumentException hesap çalışan değilse
     */
    @Transactional
    public Issued resetStaffPassword(long userId) {
        AppUser user = get(userId);
        requireStaff(user);
        return reset(user);
    }

    /**
     * Dükkân sahibinin parolasını sıfırlar (platform yöneticisi; sahibin başka dönüş yolu yok).
     *
     * @throws IllegalArgumentException hesap dükkân sahibi değilse
     */
    @Transactional
    public Issued resetOwnerPassword(long userId) {
        AppUser user = get(userId);
        if (user.getRole() != Role.OWNER) {
            throw new IllegalArgumentException("Yalnızca dükkân sahibinin parolası buradan sıfırlanır");
        }
        return reset(user);
    }

    /**
     * Kişinin kendi parolasını değiştirir.
     *
     * @return şu anki parola doğruysa ve değiştirildiyse {@code true}
     * @throws IllegalArgumentException yeni parola kurala uymuyorsa (ekran önce denetler)
     */
    @Transactional
    public boolean changeOwnPassword(long userId, String currentPassword, String newPassword) {
        if (newPassword == null || newPassword.length() < MIN_PASSWORD_LENGTH || tooLong(newPassword)) {
            throw new IllegalArgumentException("Parola en az " + MIN_PASSWORD_LENGTH + " karakter, en çok "
                    + MAX_PASSWORD_LENGTH + " bayt olmalı");
        }
        AppUser user = get(userId);
        if (currentPassword == null || !passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
            return false;
        }
        user.changePassword(passwordHash(newPassword));
        return true;
    }

    private Issued reset(AppUser user) {
        String password = TemporaryPasswords.generate();
        user.changePassword(passwordHash(password));
        return new Issued(user.getId(), user.getFullName(), user.getPhone(), password);
    }

    private static void requireStaff(AppUser user) {
        if (user.getRole() != Role.STAFF) {
            throw new IllegalArgumentException("Bu işlem yalnızca çalışan hesaplarında yapılır");
        }
    }

    private String passwordHash(String password) {
        return passwordEncoder.encode(password);
    }

    /**
     * Açılan ya da sıfırlanan hesap ve geçici parolası. Parola bir kez gösterilir, saklanmaz.
     *
     * @param phone saklama biçiminde telefon
     */
    public record Issued(long userId, String fullName, String phone, String temporaryPassword) {

        /** Parola günlüğe ya da hata iletisine düşmesin. */
        @Override
        public String toString() {
            return "Issued[userId=" + userId + ", phone=" + phone + ", temporaryPassword=***]";
        }

    }

}
