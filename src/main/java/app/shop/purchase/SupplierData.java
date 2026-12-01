package app.shop.purchase;

/**
 * Tedarikçi kartının bilgileri.
 *
 * @param phone saklama biçiminde telefon ya da {@code null}
 * @param taxNo 10 haneli vergi no ya da 11 haneli TC kimlik no; ya da {@code null}
 * @param paymentTermDays varsayılan vade, 0 ile 365 gün arası
 */
public record SupplierData(String name, String phone, String taxNo, String taxOffice, int paymentTermDays,
        String note) {
}
