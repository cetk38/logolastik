package app.shop.web.sales;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import app.shop.web.RequestIds;

/**
 * Yeni satış formu. Sepetin tamamı (müşteri, satırlar, ödeme) formun içinde taşınır;
 * sunucuda taslak tutulmaz. Artı, eksi, ürün ekleme gibi her işlemde form sunucuya gider,
 * değiştirilir ve yeniden çizilir; yalnızca "Kaydet" veritabanına yazar.
 *
 * <p>Sayı ve para alanları metin olarak alınır ki hata iletileri Türkçe ve anlaşılır olsun.
 */
public class NewSaleForm {

    /** Bir satışta en çok satır. */
    static final int MAX_LINES = 50;

    /** Tekrar koruması için formun istek kimliği. */
    private String requestId;

    // --- Müşteri (isteğe bağlı; veresiyede zorunlu) ---
    private Long customerId;
    private Long vehicleId;
    /** Müşteri arama kutusuna yazılan metin: plaka, ad ya da telefon. */
    private String customerQuery;
    /** Yeni müşteri alanları açık mı; açıksa müşteri satışla birlikte kaydedilir. */
    private boolean newCustomer;
    private String newCustomerName;
    private String newCustomerPhone;
    private String newPlate;

    // --- Satılanlar ---
    private List<Line> lines = new ArrayList<>();
    /** Ürün arama kutusuna yazılan metin. */
    private String productQuery;

    // --- Ödeme ---
    /** {@code CASH}, {@code CARD}, {@code TRANSFER} ya da {@code CREDIT} (veresiye). */
    private String payment = PaymentChoice.CASH.name();
    /** Veresiyede şimdi alınan tutar; boşsa hiç alınmadı. */
    private String paidNow;
    /** Şimdi alınan tutarın yöntemi. */
    private String paidNowMethod = PaymentChoice.CASH.name();

    private String note;

    /** Ekrandaki ödeme düğmeleri. */
    public enum PaymentChoice {
        CASH, CARD, TRANSFER,
        /** Veresiye. */
        CREDIT;

        static Optional<PaymentChoice> of(String value) {
            try {
                return value == null ? Optional.empty() : Optional.of(valueOf(value));
            } catch (IllegalArgumentException ex) {
                return Optional.empty();
            }
        }
    }

    /** Bir satış satırı. */
    public static class Line {

        private Long productId;
        private String quantity = "1";
        private String unitPrice;

        public Line() {
        }

        Line(Long productId, String unitPrice) {
            this.productId = productId;
            this.unitPrice = unitPrice;
        }

        /** 1 ile 10.000 arasında adet; geçersizse boş. */
        Optional<Integer> quantityValue() {
            if (quantity == null || !quantity.matches("[0-9]{1,5}")) {
                return Optional.empty();
            }
            int value = Integer.parseInt(quantity);
            return value >= 1 && value <= MAX_QUANTITY ? Optional.of(value) : Optional.empty();
        }

        public Long getProductId() {
            return productId;
        }

        public void setProductId(Long productId) {
            this.productId = productId;
        }

        public String getQuantity() {
            return quantity;
        }

        public void setQuantity(String quantity) {
            this.quantity = quantity;
        }

        public String getUnitPrice() {
            return unitPrice;
        }

        public void setUnitPrice(String unitPrice) {
            this.unitPrice = unitPrice;
        }

    }

    /** Bir satırda en çok adet. */
    static final int MAX_QUANTITY = 10_000;

    /** Seçili ödeme düğmesi; tanınmayan değer nakit sayılır. */
    public PaymentChoice paymentChoice() {
        return PaymentChoice.of(payment).orElse(PaymentChoice.CASH);
    }

    /** Formun istek kimliği; yoksa ya da bozuksa yenisi üretilir. */
    public UUID requestIdValue() {
        return RequestIds.parse(requestId);
    }

    /** Ürünü olmayan satırları atar (elle hazırlanmış ya da eksik gelen istek). */
    void dropEmptyLines() {
        lines.removeIf(line -> line == null || line.getProductId() == null);
    }

    /** Müşteri seçimini ve yeni müşteri alanlarını temizler. */
    void clearCustomer() {
        customerId = null;
        vehicleId = null;
        newCustomer = false;
        newCustomerName = null;
        newCustomerPhone = null;
        newPlate = null;
    }

    public String getRequestId() {
        return requestId;
    }

    public void setRequestId(String requestId) {
        this.requestId = requestId;
    }

    public Long getCustomerId() {
        return customerId;
    }

    public void setCustomerId(Long customerId) {
        this.customerId = customerId;
    }

    public Long getVehicleId() {
        return vehicleId;
    }

    public void setVehicleId(Long vehicleId) {
        this.vehicleId = vehicleId;
    }

    public String getCustomerQuery() {
        return customerQuery;
    }

    public void setCustomerQuery(String customerQuery) {
        this.customerQuery = customerQuery;
    }

    public boolean isNewCustomer() {
        return newCustomer;
    }

    public void setNewCustomer(boolean newCustomer) {
        this.newCustomer = newCustomer;
    }

    public String getNewCustomerName() {
        return newCustomerName;
    }

    public void setNewCustomerName(String newCustomerName) {
        this.newCustomerName = newCustomerName;
    }

    public String getNewCustomerPhone() {
        return newCustomerPhone;
    }

    public void setNewCustomerPhone(String newCustomerPhone) {
        this.newCustomerPhone = newCustomerPhone;
    }

    public String getNewPlate() {
        return newPlate;
    }

    public void setNewPlate(String newPlate) {
        this.newPlate = newPlate;
    }

    public List<Line> getLines() {
        return lines;
    }

    public void setLines(List<Line> lines) {
        this.lines = lines;
    }

    public String getProductQuery() {
        return productQuery;
    }

    public void setProductQuery(String productQuery) {
        this.productQuery = productQuery;
    }

    public String getPayment() {
        return payment;
    }

    public void setPayment(String payment) {
        this.payment = payment;
    }

    public String getPaidNow() {
        return paidNow;
    }

    public void setPaidNow(String paidNow) {
        this.paidNow = paidNow;
    }

    public String getPaidNowMethod() {
        return paidNowMethod;
    }

    public void setPaidNowMethod(String paidNowMethod) {
        this.paidNowMethod = paidNowMethod;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

}
