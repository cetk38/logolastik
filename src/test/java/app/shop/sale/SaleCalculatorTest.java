package app.shop.sale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import app.shop.sale.SaleCalculator.Line;
import app.shop.sale.SaleCalculator.LineAmounts;
import app.shop.sale.SaleCalculator.Totals;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Adım 3 kabul ölçütü: toplamlar kuruşu kuruşuna doğrudur. Beklenen değerler elle hesaplandı. */
class SaleCalculatorTest {

    private static final BigDecimal VAT_20 = new BigDecimal("20");

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "1 | 120.00        | 20   | 120.00        | 20.00",
            "3 | 33.33         | 20   | 99.99         | 16.67",          // 16,665 yukarı yuvarlanır
            "2 | 3250.00       | 20   | 6500.00       | 1083.33",        // 1083,333...
            "4 | 3250.00       | 20   | 13000.00      | 2166.67",        // 2166,666...
            "1 | 16800.00      | 20   | 16800.00      | 2800.00",
            "1 | 150.00        | 20   | 150.00        | 25.00",
            "4 | 25.50         | 10   | 102.00        | 9.27",           // 9,2727...
            "1 | 100.00        | 10   | 100.00        | 9.09",           // 9,0909...
            "1 | 100.00        | 1    | 100.00        | 0.99",           // 0,9900...
            "1 | 100.00        | 0    | 100.00        | 0.00",
            "1 | 100.00        | 18.5 | 100.00        | 15.61",          // 15,6118...
            "1 | 100.00        | 100  | 100.00        | 50.00",
            "1 | 0.01          | 20   | 0.01          | 0.00",           // 0,0016...
            "1 | 0.02          | 20   | 0.02          | 0.00",           // 0,0033...
            "1 | 0.03          | 20   | 0.03          | 0.01",           // 0,005 yukarı yuvarlanır
            "1 | 9999999999.99 | 20   | 9999999999.99 | 1666666666.67" }) // sütuna sığan en büyük tutar
    void lineTotalAndVat_areCorrectToTheKurus(int quantity, String unitPrice, String vatRate, String total,
            String vat) {
        LineAmounts amounts = SaleCalculator.line(quantity, new BigDecimal(unitPrice), new BigDecimal(vatRate));

        // BigDecimal.equals basamak sayısına da bakar: 20.0 ile 20.00 eşit değildir.
        assertThat(amounts.totalGross()).isEqualTo(new BigDecimal(total));
        assertThat(amounts.vat()).isEqualTo(new BigDecimal(vat));
    }

    @ParameterizedTest
    @ValueSource(ints = { 1, 5 })
    void freeLine_isValid(int quantity) {
        LineAmounts amounts = SaleCalculator.line(quantity, new BigDecimal("0.00"), VAT_20);

        assertThat(amounts).isEqualTo(new LineAmounts(new BigDecimal("0.00"), new BigDecimal("0.00")));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "2 | 3250    | 20    | 6500.00 | 1083.33",     // tam sayı girdi
            "3 | 12.5    | 20.00 | 37.50   | 6.25",        // tek ondalık
            "1 | 0       | 0     | 0.00    | 0.00",
            "1 | 120.000 | 20.0  | 120.00  | 20.00",       // sondaki sıfırlar basamak sayılmaz
            "1 | 1E+2    | 2E+1  | 100.00  | 16.67" })     // eksi ölçekli BigDecimal
    void results_alwaysHaveTwoDecimals(int quantity, String unitPrice, String vatRate, String total, String vat) {
        LineAmounts amounts = SaleCalculator.line(quantity, new BigDecimal(unitPrice), new BigDecimal(vatRate));

        assertThat(amounts.totalGross().scale()).isEqualTo(2);
        assertThat(amounts.vat().scale()).isEqualTo(2);
        assertThat(amounts).isEqualTo(new LineAmounts(new BigDecimal(total), new BigDecimal(vat)));
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, -1, Integer.MIN_VALUE })
    void quantityBelowOne_isRejected(int quantity) {
        assertThatThrownBy(() -> SaleCalculator.line(quantity, new BigDecimal("120.00"), VAT_20))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Adet en az 1 olmalı");
    }

    @Test
    void missingUnitPrice_isRejected() {
        assertThatThrownBy(() -> SaleCalculator.line(1, null, VAT_20))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Birim fiyat boş olamaz");
    }

    @ParameterizedTest
    @ValueSource(strings = { "-0.01", "-120.00", "-1" })
    void negativeUnitPrice_isRejected(String unitPrice) {
        assertThatThrownBy(() -> SaleCalculator.line(1, new BigDecimal(unitPrice), VAT_20))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Birim fiyat eksi olamaz");
    }

    @ParameterizedTest
    @ValueSource(strings = { "12.345", "0.001", "120.005", "33.3333" })
    void unitPriceWithMoreThanTwoDecimals_isRejected(String unitPrice) {
        assertThatThrownBy(() -> SaleCalculator.line(1, new BigDecimal(unitPrice), VAT_20))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Birim fiyatta en çok 2 ondalık basamak olabilir");
    }

    @Test
    void missingVatRate_isRejected() {
        assertThatThrownBy(() -> SaleCalculator.line(1, new BigDecimal("120.00"), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("KDV oranı boş olamaz");
    }

    @ParameterizedTest
    @ValueSource(strings = { "-0.01", "-20", "100.01", "101", "120" })
    void vatRateOutsideZeroToHundred_isRejected(String vatRate) {
        assertThatThrownBy(() -> SaleCalculator.line(1, new BigDecimal("120.00"), new BigDecimal(vatRate)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("KDV oranı 0 ile 100 arasında olmalı");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "1 | 10000000000.00",
            "2 | 5000000000.00",
            "3 | 3333333333.34",                 // 10.000.000.000,02
            "2147483647 | 4.66" })               // 10.007.273.795,02
    void lineTotalAboveTheColumnLimit_isRejected(int quantity, String unitPrice) {
        assertThatThrownBy(() -> SaleCalculator.line(quantity, new BigDecimal(unitPrice), VAT_20))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Satır tutarı en çok 9.999.999.999,99 TL olabilir");
    }

    @Test
    void lineTotalExactlyAtTheColumnLimit_isValid() {
        // 3 × 3.333.333.333,33 = 9.999.999.999,99
        LineAmounts amounts = SaleCalculator.line(3, new BigDecimal("3333333333.33"), VAT_20);

        assertThat(amounts.totalGross()).isEqualTo(SaleCalculator.MAX_AMOUNT);
    }

    @Test
    void maxAmount_isTheLargestValueOfTheColumn() {
        assertThat(SaleCalculator.MAX_AMOUNT).isEqualTo(new BigDecimal("9999999999.99"));
    }

    @Test
    void totals_addUpLinesWithMixedVatRates() {
        Totals totals = SaleCalculator.totals(List.of(
                line(2, "3250.00", "20"),
                line(1, "150.00", "20"),
                line(4, "25.50", "10")));

        assertThat(totals.totalGross()).isEqualTo(new BigDecimal("6752.00"));
        // 1083,33 + 25,00 + 9,27
        assertThat(totals.totalVat()).isEqualTo(new BigDecimal("1117.60"));
        assertThat(totals.lines()).containsExactly(
                new LineAmounts(new BigDecimal("6500.00"), new BigDecimal("1083.33")),
                new LineAmounts(new BigDecimal("150.00"), new BigDecimal("25.00")),
                new LineAmounts(new BigDecimal("102.00"), new BigDecimal("9.27")));
    }

    /** 0,06 TL'nin KDV'si tek seferde 0,01 çıkar; satır satır yuvarlanınca 0,01 + 0,01 = 0,02. */
    @Test
    void vatIsRoundedPerLine_notOnTheGrandTotal() {
        Totals totals = SaleCalculator.totals(List.of(line(1, "0.03", "20"), line(1, "0.03", "20")));

        assertThat(totals.totalGross()).isEqualTo(new BigDecimal("0.06"));
        assertThat(totals.totalVat()).isEqualTo(new BigDecimal("0.02"));
        assertThat(SaleCalculator.line(1, new BigDecimal("0.06"), VAT_20).vat()).isEqualTo(new BigDecimal("0.01"));
    }

    @Test
    void totalsOfASingleLine_areThatLine() {
        Totals totals = SaleCalculator.totals(List.of(line(3, "33.33", "20")));

        assertThat(totals).isEqualTo(new Totals(new BigDecimal("99.99"), new BigDecimal("16.67"),
                List.of(new LineAmounts(new BigDecimal("99.99"), new BigDecimal("16.67")))));
    }

    @Test
    void totalsHaveTwoDecimals_evenWhenInputsHaveFewer() {
        Totals totals = SaleCalculator.totals(List.of(line(2, "3250", "20"), line(1, "12.5", "10")));

        assertThat(totals.totalGross()).isEqualTo(new BigDecimal("6512.50"));
        // 1083,33 + 1,14 (1,1363...)
        assertThat(totals.totalVat()).isEqualTo(new BigDecimal("1084.47"));
    }

    @Test
    void saleWithOnlyAFreeLine_isValid() {
        Totals totals = SaleCalculator.totals(List.of(line(1, "0.00", "20")));

        assertThat(totals.totalGross()).isEqualTo(new BigDecimal("0.00"));
        assertThat(totals.totalVat()).isEqualTo(new BigDecimal("0.00"));
        assertThat(totals.lines()).hasSize(1);
    }

    @Test
    void noLines_giveZeroTotals() {
        Totals totals = SaleCalculator.totals(List.of());

        assertThat(totals.totalGross()).isEqualTo(new BigDecimal("0.00"));
        assertThat(totals.totalVat()).isEqualTo(new BigDecimal("0.00"));
        assertThat(totals.lines()).isEmpty();
    }

    @Test
    void missingLineList_isRejected() {
        assertThatThrownBy(() -> SaleCalculator.totals(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Satış satırları verilmeli");
    }

    @Test
    void missingLineInTheList_isRejected() {
        List<Line> lines = new ArrayList<>();
        lines.add(line(1, "120.00", "20"));
        lines.add(null);

        assertThatThrownBy(() -> SaleCalculator.totals(lines))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Satış satırı boş olamaz");
    }

    @Test
    void invalidLineInTheList_isRejectedWithTheLinesMessage() {
        assertThatThrownBy(() -> SaleCalculator.totals(List.of(line(1, "120.00", "20"), line(0, "120.00", "20"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Adet en az 1 olmalı");
        assertThatThrownBy(() -> SaleCalculator.totals(List.of(new Line(1, null, VAT_20))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Birim fiyat boş olamaz");
        assertThatThrownBy(() -> SaleCalculator.totals(List.of(line(1, "120.005", "20"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Birim fiyatta en çok 2 ondalık basamak olabilir");
        assertThatThrownBy(() -> SaleCalculator.totals(List.of(new Line(1, new BigDecimal("120.00"), null))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("KDV oranı boş olamaz");
        assertThatThrownBy(() -> SaleCalculator.totals(List.of(line(2, "5000000000.00", "20"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Satır tutarı en çok 9.999.999.999,99 TL olabilir");
    }

    @Test
    void grandTotal_mustFitTheColumn() {
        Totals largest = SaleCalculator.totals(List.of(line(1, "9999999999.98", "20"), line(1, "0.01", "20")));

        assertThat(largest.totalGross()).isEqualTo(SaleCalculator.MAX_AMOUNT);
        // Her satır tek başına sığar, toplam sığmaz.
        List<Line> oneKurusOver = List.of(line(1, "9999999999.99", "20"), line(1, "0.01", "20"));
        assertThatThrownBy(() -> SaleCalculator.totals(oneKurusOver))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Satış toplamı en çok 9.999.999.999,99 TL olabilir");
        List<Line> farOver = List.of(line(1, "6000000000.00", "20"), line(1, "6000000000.00", "0"));
        assertThatThrownBy(() -> SaleCalculator.totals(farOver))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Satış toplamı en çok 9.999.999.999,99 TL olabilir");
    }

    @Test
    void lines_cannotBeChanged() {
        List<Line> input = new ArrayList<>(List.of(line(1, "120.00", "20")));
        Totals totals = SaleCalculator.totals(input);

        assertThatThrownBy(() -> totals.lines().add(new LineAmounts(BigDecimal.ONE, BigDecimal.ONE)))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> totals.lines().clear()).isInstanceOf(UnsupportedOperationException.class);
        Totals empty = SaleCalculator.totals(List.of());
        assertThatThrownBy(() -> empty.lines().add(new LineAmounts(BigDecimal.ONE, BigDecimal.ONE)))
                .isInstanceOf(UnsupportedOperationException.class);

        input.add(line(1, "50.00", "20"));
        assertThat(totals.lines()).hasSize(1);
    }

    private static Line line(int quantity, String unitPrice, String vatRate) {
        return new Line(quantity, new BigDecimal(unitPrice), new BigDecimal(vatRate));
    }

}
