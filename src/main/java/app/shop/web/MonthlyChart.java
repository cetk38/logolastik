package app.shop.web;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.time.format.TextStyle;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import app.shop.common.Money;
import app.shop.report.OverviewService.MonthTotal;

/**
 * Ana ekrandaki aylık satış grafiği: sütun yükseklikleri sunucuda hesaplanır, şablon yalnızca
 * çizer (grafik kütüphanesi yok).
 *
 * @param bars eskiden yeniye; sonuncusu bu ay
 * @param best en yüksek ay; hiç satış yoksa {@code null}
 */
public record MonthlyChart(List<Bar> bars, Bar best) {

    private static final Locale TURKISH = Locale.forLanguageTag("tr-TR");

    /** Satışı olan ama çok küçük kalan ayın sütunu yine görünsün. */
    private static final int MIN_VISIBLE_PERCENT = 2;

    public static MonthlyChart of(List<MonthTotal> months) {
        BigDecimal max = months.stream().map(MonthTotal::total).max(Comparator.naturalOrder())
                .orElse(BigDecimal.ZERO);
        List<Bar> bars = months.stream().map(month -> bar(month, max, month == months.getLast())).toList();
        Bar best = max.signum() == 0 ? null
                : bars.stream().filter(bar -> bar.total().compareTo(max) == 0).reduce((a, b) -> b).orElseThrow();
        return new MonthlyChart(bars, best);
    }

    public boolean empty() {
        return best == null;
    }

    private static Bar bar(MonthTotal month, BigDecimal max, boolean current) {
        int percent = 0;
        if (month.total().signum() > 0) {
            percent = Math.max(MIN_VISIBLE_PERCENT, month.total().multiply(BigDecimal.valueOf(100))
                    .divide(max, 0, RoundingMode.HALF_UP).intValue());
        }
        return new Bar(month.month(), month.total(), percent, current);
    }

    /**
     * @param heightPercent en yüksek aya göre yükseklik (0–100)
     * @param current bu ay (henüz bitmedi)
     */
    public record Bar(YearMonth month, BigDecimal total, int heightPercent, boolean current) {

        /** "Kas" */
        public String shortName() {
            return month.getMonth().getDisplayName(TextStyle.SHORT, TURKISH);
        }

        /** "Kasım 2026" */
        public String fullName() {
            return month.getMonth().getDisplayName(TextStyle.FULL_STANDALONE, TURKISH) + " " + month.getYear();
        }

        /** "Kasım 2026: 22.950,00 TL"; sütuna dokununca grafiğin altında yazar. */
        public String label() {
            return fullName() + ": " + Money.format(total);
        }

        /** Sütunun üstündeki kısa tutar: "850", "4,5 bin", "45 bin", "1,2 mn". */
        public String compactTotal() {
            BigDecimal value = total.setScale(0, RoundingMode.HALF_UP);
            if (value.compareTo(BigDecimal.valueOf(1_000)) < 0) {
                return value.toPlainString();
            }
            if (value.compareTo(BigDecimal.valueOf(1_000_000)) < 0) {
                BigDecimal thousands = total.divide(BigDecimal.valueOf(1_000));
                return shortNumber(thousands, thousands.compareTo(BigDecimal.TEN) < 0 ? 1 : 0) + " bin";
            }
            return shortNumber(total.divide(BigDecimal.valueOf(1_000_000)), 1) + " mn";
        }

        private static String shortNumber(BigDecimal value, int decimals) {
            String text = value.setScale(decimals, RoundingMode.HALF_UP).toPlainString().replace('.', ',');
            return text.endsWith(",0") ? text.substring(0, text.length() - 2) : text;
        }
    }

}
