package app.shop.report;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Bir günün raporu, "olay günü" mantığıyla: o gün olanları gösterir ve sonradan değişmez.
 * Sonraki bir gün yapılan iptal, iptal gününün raporunda görünür; satışın yapıldığı günün
 * raporu aynı kalır. Böylece rapor o akşamki kasa sayımıyla tutar.
 *
 * @param saleCount o gün kaydedilen satış adedi (sonradan iptal edilenler dahil)
 * @param salesTotal o gün kaydedilen satışların toplamı (KDV dahil)
 * @param receivedWithSales o gün satışla birlikte alınan para, yönteme göre
 * @param receivedCollections o gün alınan borç tahsilatı (satışa bağlı olmayan), yönteme göre
 * @param creditOpened o gün kaydedilen satışlarda satış anında alınmayan kısım (açılan veresiye)
 * @param cancelledSaleCount o gün iptal edilen satış adedi (satış başka gün yapılmış olabilir)
 * @param cancelledSalesTotal o gün iptal edilen satışların toplamı
 * @param refundedWithSales o gün satış iptaliyle iptal edilen (geri verilen) para, yönteme göre
 * @param cancelledCollections o gün iptal edilen borç tahsilatları, yönteme göre
 */
public record DayReport(LocalDate day, long saleCount, BigDecimal salesTotal, MethodAmounts receivedWithSales,
        MethodAmounts receivedCollections, BigDecimal creditOpened, long cancelledSaleCount,
        BigDecimal cancelledSalesTotal, MethodAmounts refundedWithSales, MethodAmounts cancelledCollections) {

    /** O gün alınan bütün para (satışla ve borç tahsilatı), yönteme göre. */
    public MethodAmounts received() {
        return receivedWithSales.plus(receivedCollections);
    }

    /** O gün iptal edilip kasadan düşen para, yönteme göre. */
    public MethodAmounts refunded() {
        return refundedWithSales.plus(cancelledCollections);
    }

    /** Kasa: o gün alınan − o gün iptal edilen (geri verilen), yönteme göre. */
    public MethodAmounts net() {
        return received().minus(refunded());
    }

    /** O gün hiçbir satış, tahsilat ya da iptal yok. */
    public boolean empty() {
        return saleCount == 0 && cancelledSaleCount == 0 && received().isZero() && refunded().isZero();
    }

}
