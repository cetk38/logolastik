package app.shop.sale;

import java.math.BigDecimal;

import app.shop.payment.PaymentMethod;

/** Satışın ödemesinin nasıl alındığı. */
public sealed interface SalePayment {

    /** Tutarın tamamı satış anında alındı (nakit, kart ya da havale). */
    record Paid(PaymentMethod method) implements SalePayment {
    }

    /**
     * Veresiye: tutarın tamamı ya da bir kısmı sonraya kaldı.
     *
     * @param paidNow şimdi alınan tutar; 0 olabilir, satış tutarını aşamaz
     * @param method şimdi alınan tutarın yöntemi; {@code paidNow} 0 ise kullanılmaz
     */
    record Credit(BigDecimal paidNow, PaymentMethod method) implements SalePayment {
    }

}
