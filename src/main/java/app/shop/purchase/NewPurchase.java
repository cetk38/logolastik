package app.shop.purchase;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import app.shop.payment.PaymentMethod;

/**
 * Kaydedilecek alış faturası.
 *
 * @param documentNo toptancının fatura no'su ya da {@code null}
 * @param dueDate vade tarihi; {@code null} ise fatura tarihi + tedarikçinin varsayılan vadesi.
 *        Peşin alışta yok sayılır (vade fatura tarihidir).
 * @param paidNow peşin alışta ödeme yöntemi (tutarın tamamı alışla birlikte ödenir);
 *        vadeli alışta {@code null}
 * @param requestId formun istek kimliği (tekrar koruması) ya da {@code null}
 */
public record NewPurchase(long supplierId, String documentNo, LocalDate invoiceDate, LocalDate dueDate,
        PaymentMethod paidNow, List<Line> lines, String note, UUID requestId) {

    /** @param unitCostGross birim alış fiyatı, KDV dahil */
    public record Line(long productId, int quantity, BigDecimal unitCostGross) {
    }

}
