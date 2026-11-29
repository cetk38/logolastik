package app.shop.web.customers;

/**
 * Müşteri ve araç seçen formun alanları (yeni satış, yeni emanet). Seçim formun içinde
 * taşınır: kayıtlı araç ya da müşteri seçilir, ya da yeni müşteri alanları doldurulur.
 *
 * @see CustomerPicker
 */
public interface CustomerChoice {

    Long getCustomerId();

    void setCustomerId(Long customerId);

    Long getVehicleId();

    void setVehicleId(Long vehicleId);

    /** Müşteri arama kutusuna yazılan metin: plaka, ad ya da telefon. */
    String getCustomerQuery();

    void setCustomerQuery(String customerQuery);

    /** Yeni müşteri alanları açık mı; açıksa müşteri kayıtla birlikte açılır. */
    boolean isNewCustomer();

    void setNewCustomer(boolean newCustomer);

    String getNewCustomerName();

    void setNewCustomerName(String newCustomerName);

    String getNewCustomerPhone();

    void setNewCustomerPhone(String newCustomerPhone);

    /**
     * Yeni aracın plakası: yeni müşteride isteğe bağlı plaka; araç zorunluysa araçsız seçilen
     * müşteriye eklenecek aracın plakası.
     */
    String getNewPlate();

    void setNewPlate(String newPlate);

    /** Müşteri seçimini ve yeni müşteri alanlarını temizler. */
    default void clearCustomer() {
        setCustomerId(null);
        setVehicleId(null);
        setNewCustomer(false);
        setNewCustomerName(null);
        setNewCustomerPhone(null);
        setNewPlate(null);
    }

}
