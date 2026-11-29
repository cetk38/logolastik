package app.shop.web.debts;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import app.shop.common.Money;
import app.shop.payment.PaymentMethod;
import app.shop.web.RequestIds;

import org.springframework.validation.Errors;

/** Tahsilat al: tutar, yöntem ve isteğe bağlı not. */
public class CollectionForm {

    private String amount;
    private String method = PaymentMethod.CASH.name();
    private String note;

    /** Tekrar koruması için formun istek kimliği. */
    private String requestId;

    /** Kayıttan sonra dönülecek ekran: {@code veresiye} ya da boş (müşteri sayfası). */
    private String back;

    /**
     * @param debt müşterinin şu anki borcu; tutar bundan fazla olamaz
     */
    public void validate(Errors errors, BigDecimal debt) {
        Optional<BigDecimal> parsed = Money.parse(amount);
        if (amount == null) {
            errors.rejectValue("amount", "required", "Tutar boş olamaz");
        } else if (parsed.isEmpty()) {
            errors.rejectValue("amount", "invalid", "Tutarı rakamla yazın, ör. 1.000 ya da 1.000,50");
        } else if (parsed.get().signum() <= 0) {
            errors.rejectValue("amount", "zero", "Tutar sıfırdan büyük olmalı");
        } else if (parsed.get().compareTo(debt) > 0) {
            rejectAboveDebt(errors, debt);
        }
        if (methodValue().isEmpty()) {
            errors.rejectValue("method", "required", "Ödeme yöntemini seçin: Nakit, Kart ya da Havale");
        }
        if (note != null && note.length() > 500) {
            errors.rejectValue("note", "tooLong", "Not en fazla 500 karakter olabilir");
        }
    }

    /** Tutar borçtan fazla: borcu söyleyen ileti. */
    static void rejectAboveDebt(Errors errors, BigDecimal debt) {
        errors.rejectValue("amount", "aboveDebt", "Müşterinin borcu %s; bundan fazla tahsilat alınamaz"
                .formatted(Money.format(debt)));
    }

    /** Geçerli tutar; {@link #validate} hatasız geçtiyse dolu. */
    public BigDecimal amountValue() {
        return Money.parse(amount).orElseThrow();
    }

    public Optional<PaymentMethod> methodValue() {
        try {
            return method == null ? Optional.empty() : Optional.of(PaymentMethod.valueOf(method));
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
    }

    /** Formun istek kimliği; yoksa ya da bozuksa yenisi üretilir. */
    public UUID requestIdValue() {
        return RequestIds.parse(requestId);
    }

    /** Veresiye listesinden mi gelindi? */
    public boolean fromDebts() {
        return CollectionController.BACK_TO_DEBTS.equals(back);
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

    public String getBack() {
        return back;
    }

    public void setBack(String back) {
        this.back = back;
    }

}
