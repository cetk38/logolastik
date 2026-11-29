package app.shop.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

import app.shop.report.OverviewService.MonthTotal;

import org.junit.jupiter.api.Test;

/** Ana ekrandaki aylık grafik: sütun yükseklikleri ve etiketler. */
class MonthlyChartTest {

    @Test
    void heights_areRelativeToTheBestMonth_andSmallMonthsStayVisible() {
        MonthlyChart chart = MonthlyChart.of(months("0", "10", "45200", "22600", "30000"));

        assertThat(chart.bars()).extracting(MonthlyChart.Bar::heightPercent).containsExactly(0, 2, 100, 50, 66);
        assertThat(chart.best().month()).isEqualTo(YearMonth.of(2026, 3));
        assertThat(chart.best().fullName()).isEqualTo("Mart 2026");
        assertThat(chart.bars().getLast().current()).isTrue();
        assertThat(chart.bars().getFirst().current()).isFalse();
        assertThat(chart.bars().getFirst().shortName()).isEqualTo("Oca");
        assertThat(chart.empty()).isFalse();
    }

    @Test
    void noSales_meansAnEmptyChart() {
        MonthlyChart chart = MonthlyChart.of(months("0", "0", "0"));

        assertThat(chart.empty()).isTrue();
        assertThat(chart.bars()).extracting(MonthlyChart.Bar::heightPercent).containsOnly(0);
    }

    @Test
    void compactTotals() {
        MonthlyChart chart = MonthlyChart.of(months("850", "4520", "45200", "1250000", "999.60", "10000"));

        assertThat(chart.bars()).extracting(MonthlyChart.Bar::compactTotal)
                .containsExactly("850", "4,5 bin", "45 bin", "1,3 mn", "1 bin", "10 bin");
    }

    @Test
    void turkishMonthNames() {
        MonthlyChart chart = MonthlyChart.of(List.of(new MonthTotal(YearMonth.of(2026, 2), BigDecimal.ONE),
                new MonthTotal(YearMonth.of(2026, 8), BigDecimal.ONE), new MonthTotal(YearMonth.of(2026, 10), BigDecimal.ONE)));

        assertThat(chart.bars()).extracting(MonthlyChart.Bar::shortName).containsExactly("Şub", "Ağu", "Eki");
        assertThat(chart.bars()).extracting(MonthlyChart.Bar::fullName)
                .containsExactly("Şubat 2026", "Ağustos 2026", "Ekim 2026");
    }

    /** Ocak 2026'dan başlayan aylar. */
    private static List<MonthTotal> months(String... totals) {
        List<MonthTotal> months = new ArrayList<>();
        for (int i = 0; i < totals.length; i++) {
            months.add(new MonthTotal(YearMonth.of(2026, 1).plusMonths(i), new BigDecimal(totals[i])));
        }
        return months;
    }

}
