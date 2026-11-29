package app.shop.tire;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class TireSizeTest {

    private static final TireSize SIZE_205_55_16 = new TireSize(205, 55, new BigDecimal("16"));

    /** Adım 2 kabul ölçütü: tarifteki dört yazım aynı ebadı verir. */
    @ParameterizedTest
    @ValueSource(strings = { "2055516", "205 55 16", "205/55 R16", "205/55r16" })
    void theFourSpellingsInTheSpec_areTheSameSize(String typed) {
        assertThat(TireSize.parse(typed)).contains(SIZE_205_55_16);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "205/55R16",
            "205/55 r 16",
            "205-55-16",
            "205/55/16",
            "205/55 ZR16",
            "205/55ZR16",
            "  205 / 55  R 16 ",
            "205 55 R16",
            "205/55 16",
            "20555R16",             // ustaların sık kullandığı bitişik yazım
            "20555r16",
            "20555ZR16",
            "205.55.16",
            "205,55,16" })
    void otherCommonSpellings_areTheSameSizeToo(String typed) {
        assertThat(TireSize.parse(typed)).contains(SIZE_205_55_16);
    }

    @ParameterizedTest
    @ValueSource(strings = { "205/55 R16C", "2055516C", "205/55 R16 C", "205/55r16c" })
    void trailingCommercialMark_isIgnored(String typed) {
        assertThat(TireSize.parse(typed)).contains(SIZE_205_55_16);
    }

    @ParameterizedTest
    @ValueSource(strings = { "315/80 R22.5", "315/80 R22,5", "315 80 22.5", "315/80R22.5" })
    void halfInchRims_areAcceptedInSeparatedForm(String typed) {
        assertThat(TireSize.parse(typed)).contains(new TireSize(315, 80, new BigDecimal("22.5")));
    }

    @ParameterizedTest
    @CsvSource({
            "1757013,      175, 70, 13",
            "185/65 R15,   185, 65, 15",
            "215/75 R16C,  215, 75, 16",
            "225/45 ZR17,  225, 45, 17",
            "125/80 R12,   125, 80, 12",
            "395/85 R20,   395, 85, 20",
            "275/30 R24,   275, 30, 24" })
    void differentSizes_areRead(String typed, int width, int aspectRatio, String rim) {
        assertThat(TireSize.parse(typed)).contains(new TireSize(width, aspectRatio, new BigDecimal(rim)));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {
            "",
            "   ",
            "205/55",               // jant yok
            "195 R14C",             // yanak oranı yok
            "7.50 R16",
            "12 R22.5",
            "12345678",             // sekiz hane
            "205551",               // altı hane
            "9995516",              // genişlik aralık dışında
            "2055599",              // jant aralık dışında
            "2051516",              // yanak oranı aralık dışında
            "205/55 R16.3",         // jant ancak tam ya da buçuklu olur
            "3158022.5",            // buçuklu jant bitişik yazılmaz
            "205/55 R16 kış",       // fazladan kelime
            "michelin",
            "a2055516" })
    void anythingElse_isNotASize(String typed) {
        assertThat(TireSize.parse(typed)).isEmpty();
    }

    @Test
    void rimIsKeptWithOneDecimal_soThatEqualSizesAreEqual() {
        TireSize whole = new TireSize(205, 55, new BigDecimal("16"));
        TireSize withZero = new TireSize(205, 55, new BigDecimal("16.0"));
        TireSize withZeros = new TireSize(205, 55, new BigDecimal("16.00"));

        assertThat(whole).isEqualTo(withZero).isEqualTo(withZeros);
        assertThat(whole.rim()).isEqualTo(new BigDecimal("16.0"));
        assertThat(whole).hasSameHashCodeAs(withZeros);
    }

    @Test
    void outOfRangeValues_cannotBeConstructed() {
        assertThatThrownBy(() -> new TireSize(100, 55, new BigDecimal("16"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TireSize(205, 10, new BigDecimal("16"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TireSize(205, 55, new BigDecimal("30"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TireSize(205, 55, new BigDecimal("16.2"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TireSize(205, 55, null)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @CsvSource({
            "2055516,        205/55 R16",
            "315/80 R22.5,   315/80 R22.5",
            "215/75 R16C,    215/75 R16",
            "225/45 ZR17,    225/45 R17" })
    void sizeIsShownInOneForm(String typed, String shown) {
        assertThat(TireSize.parse(typed).orElseThrow().format()).isEqualTo(shown);
    }

    @Test
    void whatIsShown_isReadBackAsTheSameSize() {
        TireSize size = new TireSize(315, 80, new BigDecimal("22.5"));

        assertThat(TireSize.parse(size.format())).contains(size);
    }

}
