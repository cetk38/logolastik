package app.shop.report;

import java.math.BigDecimal;

import app.shop.payment.PaymentMethod;

/** Ödeme yöntemine göre tutarlar (her biri 2 ondalık). */
public record MethodAmounts(BigDecimal cash, BigDecimal card, BigDecimal transfer) {

    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2);

    public static final MethodAmounts NONE = new MethodAmounts(ZERO, ZERO, ZERO);

    public BigDecimal of(PaymentMethod method) {
        return switch (method) {
            case CASH -> cash;
            case CARD -> card;
            case TRANSFER -> transfer;
        };
    }

    public BigDecimal total() {
        return cash.add(card).add(transfer);
    }

    public MethodAmounts plus(MethodAmounts other) {
        return new MethodAmounts(cash.add(other.cash), card.add(other.card), transfer.add(other.transfer));
    }

    public MethodAmounts minus(MethodAmounts other) {
        return new MethodAmounts(cash.subtract(other.cash), card.subtract(other.card),
                transfer.subtract(other.transfer));
    }

    /** Bütün tutarlar sıfır mı? */
    public boolean isZero() {
        return cash.signum() == 0 && card.signum() == 0 && transfer.signum() == 0;
    }

    /** Yönteme göre tutarı verilen değerle değiştirir. */
    MethodAmounts with(PaymentMethod method, BigDecimal amount) {
        return switch (method) {
            case CASH -> new MethodAmounts(amount, card, transfer);
            case CARD -> new MethodAmounts(cash, amount, transfer);
            case TRANSFER -> new MethodAmounts(cash, card, amount);
        };
    }

}
