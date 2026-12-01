package app.shop.web.purchases;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import app.shop.common.Money;
import app.shop.payment.PaymentMethod;
import app.shop.web.RequestIds;

import org.springframework.validation.Errors;

/** Tedarikçiye ödeme: tutar, yöntem ve isteğe bağlı not. */
public class SupplierPaymentForm {

    private String amount;
    private String method = PaymentMethod.TRANSFER.name();
    private String note;

    /** Tekrar koruması için formun istek kimliği. */
    private String requestId;

    /** @param payable tedarikçiye şu anki borç; tutar bundan fazla olamaz */
    void validate(Errors errors, BigDecimal payable) {
        Optional<BigDecimal> parsed = Money.parse(amount);
        if (amount == null) {
            errors.rejectValue("amount", "required", "Tutar boş olamaz");
        } else if (parsed.isEmpty()) {
            errors.rejectValue("amount", "invalid", "Tutarı rakamla yazın, ör. 10.000 ya da 10.000,50");
        } else if (parsed.get().signum() <= 0) {
            errors.rejectValue("amount", "zero", "Tutar sıfırdan büyük olmalı");
        } else if (parsed.get().compareTo(payable) > 0) {
            rejectAbovePayable(errors, payable);
        }
        if (methodValue().isEmpty()) {
            errors.rejectValue("method", "required", "Ödeme yöntemini seçin: Nakit, Kart ya da Havale");
        }
        if (note != null && note.length() > 500) {
            errors.rejectValue("note", "tooLong", "Not en fazla 500 karakter olabilir");
        }
    }

    static void rejectAbovePayable(Errors errors, BigDecimal payable) {
        errors.rejectValue("amount", "abovePayable", "Tedarikçiye borç %s; bundan fazla ödeme yazılamaz"
                .formatted(Money.format(payable)));
    }

    BigDecimal amountValue() {
        return Money.parse(amount).orElseThrow();
    }

    Optional<PaymentMethod> methodValue() {
        try {
            return method == null ? Optional.empty() : Optional.of(PaymentMethod.valueOf(method));
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
    }

    UUID requestIdValue() {
        return RequestIds.parse(requestId);
    }

    public String getAmount() {
        return amount;
    }

    public void setAmount(String amount) {
        this.amount = amount;
    }

    public String getMethod() {
        return method;
    }

    public void setMethod(String method) {
        this.method = method;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public String getRequestId() {
        return requestId;
    }

    public void setRequestId(String requestId) {
        this.requestId = requestId;
    }

}
