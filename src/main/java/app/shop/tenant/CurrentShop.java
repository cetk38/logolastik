package app.shop.tenant;

import java.time.LocalDate;

/**
 * Oturumdaki kullanıcının dükkânı; şablonlara bu biçimde verilir.
 *
 * @param readOnly askıda ya da abonelik süresi geçmiş: kayıtlar görüntülenir, yeni kayıt girilmez
 * @param suspended platform yöneticisi askıya aldı
 */
public record CurrentShop(long id, String name, boolean readOnly, boolean suspended, LocalDate subscriptionEndsOn) {
}
