package app.shop.ledger;

import java.math.BigDecimal;

/** Borcu olan müşteri. */
public record Debtor(long customerId, String fullName, String phone, BigDecimal debt) {
}
