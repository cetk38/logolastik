package app.shop.web.purchases;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import app.shop.common.Money;
import app.shop.payment.PaymentMethod;
import app.shop.web.RequestIds;

/**
 * Yeni alış formu. Satırların tamamı formun içindedir (sunucuda taslak tutulmaz); ara düğmeler
 * formu {@code /alis/yeni/guncelle} adresine gönderir, yalnızca "Kaydet" alışı yazar.
 */
public class NewPurchaseForm {

    /** Bir alışta en çok satır. */
    static final int MAX_LINES = 100;

    /** Bir satırda en çok adet. */
    static final int MAX_QUANTITY = 10_000;

    /** Ödeme seçimi: vadeli ya da peşin (yöntemiyle). */
    enum PaymentChoice {
        TERM,
        CASH,
        CARD,
        TRANSFER;

        static Optional<PaymentChoice> of(String value) {
            try {
                return value == null ? Optional.empty() : Optional.of(valueOf(value));
            } catch (IllegalArgumentException ex) {
                return Optional.empty();
            }
        }

        /** Peşinde ödeme yöntemi; vadelide boş. */
        Optional<PaymentMethod> method() {
            return this == TERM ? Optional.empty() : Optional.of(PaymentMethod.valueOf(name()));
        }
    }

    private String requestId;
    private Long supplierId;
    private String documentNo;
    /** {@code yyyy-MM-dd} (tarih alanı). */
    private String invoiceDate;
    private String payment = PaymentChoice.TERM.name();
    /** {@code yyyy-MM-dd}; boşsa fatura tarihi + tedarikçinin vadesi. */
    private String dueDate;
    private List<Line> lines = new ArrayList<>();
    private String productQuery;
    private String note;

    /** Formun istek kimliği; yoksa ya da bozuksa yenisi üretilir. */
    UUID requestIdValue() {
        return RequestIds.parse(requestId);
    }

    Optional<LocalDate> invoiceDateValue() {
        return date(invoiceDate);
    }

    Optional<LocalDate> dueDateValue() {
        return date(dueDate);
    }

    Optional<PaymentChoice> paymentChoice() {
        return PaymentChoice.of(payment);
    }

    /** Ürünü olmayan satırları atar (elle hazırlanmış ya da eksik gelen istek). */
    void dropEmptyLines() {
        lines.removeIf(line -> line == null || line.getProductId() == null);
    }

    private static Optional<LocalDate> date(String text) {
        try {
            return text == null ? Optional.empty() : Optional.of(LocalDate.parse(text));
        } catch (DateTimeParseException ex) {
            return Optional.empty();
        }
    }

    /** Bir alış satırı. */
    public static class Line {

        private Long productId;
        private String quantity = "1";
        private String unitCost;

        public Line() {
        }

        Line(Long productId, String unitCost) {
            this.productId = productId;
            this.unitCost = unitCost;
        }

        /** 1 ile 10.000 arasında adet; geçersizse boş. */
        Optional<Integer> quantityValue() {
            if (quantity == null || !quantity.matches("[0-9]{1,5}")) {
                return Optional.empty();
            }
            int value = Integer.parseInt(quantity);
            return value >= 1 && value <= MAX_QUANTITY ? Optional.of(value) : Optional.empty();
        }

        /** Sıfır ya da daha büyük birim alış fiyatı; geçersizse boş. */
        Optional<BigDecimal> unitCostValue() {
            return Money.parse(unitCost).filter(value -> value.signum() >= 0);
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

        public String getUnitCost() {
            return unitCost;
        }

        public void setUnitCost(String unitCost) {
            this.unitCost = unitCost;
        }

    }

    public String getRequestId() {
        return requestId;
    }

    public void setRequestId(String requestId) {
        this.requestId = requestId;
    }

    public Long getSupplierId() {
        return supplierId;
    }

    public void setSupplierId(Long supplierId) {
        this.supplierId = supplierId;
    }

    public String getDocumentNo() {
        return documentNo;
    }

    public void setDocumentNo(String documentNo) {
        this.documentNo = documentNo;
    }

    public String getInvoiceDate() {
        return invoiceDate;
    }

    public void setInvoiceDate(String invoiceDate) {
        this.invoiceDate = invoiceDate;
    }

    public String getPayment() {
        return payment;
    }

    public void setPayment(String payment) {
        this.payment = payment;
    }

    public String getDueDate() {
        return dueDate;
    }

    public void setDueDate(String dueDate) {
        this.dueDate = dueDate;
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

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

}
