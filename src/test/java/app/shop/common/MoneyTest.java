package app.shop.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.Locale;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class MoneyTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "16800          | 16800.00",
            "16.800         | 16800.00",      // nokta binlik ayracıdır
            "16.800,50      | 16800.50",
            "16800,5        | 16800.50",
            "16800,50       | 16800.50",
            "1.234.567,89   | 1234567.89",
            "1.234.567      | 1234567.00",
            "16800.5        | 16800.50",      // telefon klavyesi yalnızca nokta sunabilir
            "16800.50       | 16800.50",
            "16.80          | 16.80",
            "0              | 0.00",          // ücretsiz hizmet
            "0,00           | 0.00",
            "0,5            | 0.50",
            "3250 TL        | 3250.00",
            "3.250,00TL     | 3250.00",
            "₺3250          | 3250.00",
            "3250 tl        | 3250.00",
            "16 800         | 16800.00",
            "'  3250  '     | 3250.00",
            "9999999999,99  | 9999999999.99" })
    void validAmounts_areParsedToTwoDecimals(String input, String expected) {
        assertThat(Money.parse(input)).contains(new BigDecimal(expected));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {
            "",
            "   ",
            "TL",
            "abc",
            "12a",
            "-5",
            "16,805",             // ikiden fazla ondalık
            "16800.505",
            "1.2.3",
            "16.8000",
            "12.34,5",            // bozuk binlik grubu
            "1,2,3",
            ",",
            ".",
            ",50",
            "16800,",
            "10000000000",        // sütuna sığmaz (11 hane)
            "0.800" })
    void invalidAmounts_areRejected(String input) {
        assertThat(Money.parse(input)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "16800        | 16.800,00 TL",
            "0            | 0,00 TL",
            "0.5          | 0,50 TL",
            "999.99       | 999,99 TL",
            "1000         | 1.000,00 TL",
            "1234567.891  | 1.234.567,89 TL",
            "1234567.895  | 1.234.567,90 TL",   // HALF_UP
            "-1250        | -1.250,00 TL",
            "-0.5         | -0,50 TL" })
    void amounts_areShownInTurkishFormat(String amount, String shown) {
        assertThat(Money.format(new BigDecimal(amount))).isEqualTo(shown);
    }

    @Test
    void formatOfNothing_isEmpty() {
        assertThat(Money.format(null)).isEmpty();
        assertThat(Money.formatPlain(null)).isEmpty();
    }

    @Test
    void formatPlain_hasNoCurrency() {
        assertThat(Money.formatPlain(new BigDecimal("16800"))).isEqualTo("16.800,00");
    }

    @Test
    void format_doesNotDependOnTheServersLanguage() {
        Locale original = Locale.getDefault();
        try {
            for (Locale locale : new Locale[] { Locale.US, Locale.forLanguageTag("tr-TR"), Locale.GERMANY }) {
                Locale.setDefault(locale);
                assertThat(Money.format(new BigDecimal("16800.5"))).isEqualTo("16.800,50 TL");
                assertThat(Money.parse("16.800,50")).contains(new BigDecimal("16800.50"));
            }
        } finally {
            Locale.setDefault(original);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "0.00", "0.05", "12.30", "999.99", "1000.00", "16800.50", "1234567.89", "9999999999.99" })
    void whatIsShownInAForm_isReadBackUnchanged(String amount) {
        BigDecimal value = new BigDecimal(amount);

        assertThat(Money.parse(Money.formatPlain(value))).contains(value);
        assertThat(Money.parse(Money.format(value))).contains(value);
    }

}
