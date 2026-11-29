package app.shop.sale;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Kaydedilecek satış.
 *
 * @param customerId müşteri ya da {@code null} (perakende satış); veresiyede zorunlu
 * @param vehicleId araç ya da {@code null}; verilirse müşterinin aracı olmalıdır (çağıran denetler)
 * @param lines satılanlar; en az bir satır
 * @param payment ödemenin nasıl alındığı
 * @param requestId formun istek kimliği (tekrar koruması) ya da {@code null}
 */
public record NewSale(Long customerId, Long vehicleId, List<Line> lines, SalePayment payment, String note,
        UUID requestId) {

    /**
     * @param quantity satılan adet; sıfırdan büyük
     * @param unitPriceGross satış anındaki KDV dahil birim fiyat (ürün kartındakinden farklı olabilir)
     */
    public record Line(long productId, int quantity, BigDecimal unitPriceGross) {
    }

}
