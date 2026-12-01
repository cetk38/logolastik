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
 * @param paidToSuppliers o gün tedarikçilere ödenen para (peşin alış dahil), yönteme göre
 * @param cancelledSupplierPayments o gün iptal edilen tedarikçi ödemeleri (kasaya geri döner), yönteme göre
 */
public record DayReport(LocalDate day, long saleCount, BigDecimal salesTotal, MethodAmounts receivedWithSales,
        MethodAmounts receivedCollections, BigDecimal creditOpened, long cancelledSaleCount,
        BigDecimal cancelledSalesTotal, MethodAmounts refundedWithSales, MethodAmounts cancelledCollections,
        MethodAmounts paidToSuppliers, MethodAmounts cancelledSupplierPayments) {

    /** O gün alınan bütün para (satışla ve borç tahsilatı), yönteme göre. */
    public MethodAmounts received() {
        return receivedWithSales.plus(receivedCollections);
    }

    /** O gün iptal edilip kasadan düşen para, yönteme göre. */
    public MethodAmounts refunded() {
        return refundedWithSales.plus(cancelledCollections);
    }

    /** O gün tedarikçilere ödenip kasadan çıkan para (iptal edilenler geri eklenmiş), yönteme göre. */
    public MethodAmounts paidOut() {
        return paidToSuppliers.minus(cancelledSupplierPayments);
    }

    /**
     * Kasa: o gün alınan − o gün iptal edilen (geri verilen) − tedarikçilere ödenen, yönteme göre.
     */
    public MethodAmounts net() {
        return received().minus(refunded()).minus(paidOut());
    }

    /** O gün hiçbir satış, tahsilat, ödeme ya da iptal yok. */
    public boolean empty() {
        return saleCount == 0 && cancelledSaleCount == 0 && received().isZero() && refunded().isZero()
                && paidToSuppliers.isZero() && cancelledSupplierPayments.isZero();
    }

}
