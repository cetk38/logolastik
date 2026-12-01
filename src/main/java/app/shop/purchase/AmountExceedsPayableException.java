package app.shop.purchase;

import java.math.BigDecimal;

/** Ödeme tutarı tedarikçiye olan borçtan fazla (borç yoksa her tutar fazladır). */
public class AmountExceedsPayableException extends RuntimeException {

    private final BigDecimal payable;

    AmountExceedsPayableException(BigDecimal payable) {
        super("Ödeme tutarı tedarikçiye olan borçtan fazla olamaz");
        this.payable = payable;
    }

    /** Tedarikçiye şu anki borç; borç yoksa sıfır. */
    public BigDecimal payable() {
        return payable;
    }

}
