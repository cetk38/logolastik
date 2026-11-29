package app.shop.customer;

/**
 * Müşteri bilgileri, saklama biçiminde (telefon 10 hane, vergi no yalnızca rakam).
 * Boş alanlar {@code null} gelir.
 */
public record CustomerData(String fullName, String phone, CustomerType type, String taxNo, String note) {
}
