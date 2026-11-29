package app.shop.sale;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

import app.shop.common.Money;

/**
 * Satış tutarlarını hesaplar. Fiyatlar KDV dahildir; KDV, her satırın KDV dahil
 * tutarının içinden ayrılır ve satır satır yuvarlanır ({@code HALF_UP}). Satışın KDV'si
 * satır KDV'lerinin toplamıdır; genel toplamdan yeniden hesaplanmaz.
 */
public final class SaleCalculator {

    /** {@code NUMERIC(12,2)} sütununa sığan en büyük tutar: 9.999.999.999,99 */
    public static final BigDecimal MAX_AMOUNT = new BigDecimal("9999999999.99");

    /** Kuruş hanesi; veritabanındaki {@code NUMERIC(12,2)} ile aynı. */
    private static final int SCALE = 2;

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /** Bir satış satırının girdisi. */
    public record Line(int quantity, BigDecimal unitPriceGross, BigDecimal vatRate) {
    }

    /** Bir satırın hesaplanan tutarları (ikisi de 2 ondalık). */
    public record LineAmounts(BigDecimal totalGross, BigDecimal vat) {
    }

    /** Satışın toplamları; {@code lines} girdiyle aynı sırada. */
    public record Totals(BigDecimal totalGross, BigDecimal totalVat, List<LineAmounts> lines) {
    }

    private SaleCalculator() {
    }

    /**
     * Bir satırın tutarlarını hesaplar. Satır tutarı {@code birim fiyat × adet} (tam,
     * yuvarlama yok); KDV bu tutarın içindedir: {@code tutar × oran / (100 + oran)},
     * kuruşa {@code HALF_UP} ile yuvarlanır. Sıfır fiyat geçerlidir (ücretsiz hizmet).
     *
     * @param quantity adet, en az 1
     * @param unitPriceGross KDV dahil birim fiyat; eksi olamaz, en çok 2 ondalık basamak
     * @param vatRate KDV oranı (yüzde), 0-100; buçuklu olabilir ({@code 18.5})
     * @throws IllegalArgumentException girdi geçersizse ya da satır tutarı
     *         {@link #MAX_AMOUNT} değerini aşıyorsa
     */
    public static LineAmounts line(int quantity, BigDecimal unitPriceGross, BigDecimal vatRate) {
        if (quantity < 1) {
            throw new IllegalArgumentException("Adet en az 1 olmalı");
        }
        if (unitPriceGross == null) {
            throw new IllegalArgumentException("Birim fiyat boş olamaz");
        }
        if (unitPriceGross.signum() < 0) {
            throw new IllegalArgumentException("Birim fiyat eksi olamaz");
        }
        // Sondaki sıfırlar basamak sayılmaz: 120.000 geçerlidir, 120.005 değildir.
        if (unitPriceGross.stripTrailingZeros().scale() > SCALE) {
            throw new IllegalArgumentException("Birim fiyatta en çok 2 ondalık basamak olabilir");
        }
        if (vatRate == null) {
            throw new IllegalArgumentException("KDV oranı boş olamaz");
        }
        if (vatRate.signum() < 0 || vatRate.compareTo(HUNDRED) > 0) {
            throw new IllegalArgumentException("KDV oranı 0 ile 100 arasında olmalı");
        }
        BigDecimal totalGross = unitPriceGross.multiply(BigDecimal.valueOf(quantity))
                .setScale(SCALE, RoundingMode.UNNECESSARY);
        if (totalGross.compareTo(MAX_AMOUNT) > 0) {
            throw new IllegalArgumentException("Satır tutarı en çok " + Money.format(MAX_AMOUNT) + " olabilir");
        }
        BigDecimal vat = totalGross.multiply(vatRate).divide(HUNDRED.add(vatRate), SCALE, RoundingMode.HALF_UP);
        return new LineAmounts(totalGross, vat);
    }

    /**
     * Satışın toplamlarını hesaplar: satır tutarlarının ve satır KDV'lerinin toplamı. KDV
     * önce satırda yuvarlanır, sonra toplanır. Satır yoksa toplamlar {@code 0.00} olur.
     *
     * @return toplamlar; {@code lines} girdiyle aynı sırada ve değiştirilemez
     * @throws IllegalArgumentException liste ya da bir satır {@code null} ise, bir satır
     *         geçersizse ya da genel toplam {@link #MAX_AMOUNT} değerini aşıyorsa
     */
    public static Totals totals(List<Line> lines) {
        if (lines == null) {
            throw new IllegalArgumentException("Satış satırları verilmeli");
        }
        BigDecimal totalGross = BigDecimal.ZERO.setScale(SCALE);
        BigDecimal totalVat = BigDecimal.ZERO.setScale(SCALE);
        List<LineAmounts> amounts = new ArrayList<>(lines.size());
        for (Line line : lines) {
            if (line == null) {
                throw new IllegalArgumentException("Satış satırı boş olamaz");
            }
            LineAmounts lineAmounts = line(line.quantity(), line.unitPriceGross(), line.vatRate());
            totalGross = totalGross.add(lineAmounts.totalGross());
            totalVat = totalVat.add(lineAmounts.vat());
            amounts.add(lineAmounts);
        }
        if (totalGross.compareTo(MAX_AMOUNT) > 0) {
            throw new IllegalArgumentException("Satış toplamı en çok " + Money.format(MAX_AMOUNT) + " olabilir");
        }
        return new Totals(totalGross, totalVat, List.copyOf(amounts));
    }

}
