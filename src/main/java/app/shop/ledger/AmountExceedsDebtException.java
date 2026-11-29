package app.shop.ledger;

import java.math.BigDecimal;

/** Tahsilat tutarı müşterinin borcundan fazla (borcu yoksa her tutar fazladır). */
public class AmountExceedsDebtException extends RuntimeException {

    private final BigDecimal debt;

    AmountExceedsDebtException(BigDecimal debt) {
        super("Tahsilat tutarı müşterinin borcundan fazla olamaz");
        this.debt = debt;
    }

    /** Müşterinin şu anki borcu; borcu yoksa sıfır. */
    public BigDecimal debt() {
        return debt;
    }

}
