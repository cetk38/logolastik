package app.shop.common;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SearchTextTest {

    @ParameterizedTest
    @CsvSource({
            "Şükrü Çağlar,            sukru caglar",
            "ŞÜKRÜ ÇAĞLAR,            sukru caglar",
            "sukru caglar,            sukru caglar",
            "İbrahim IŞIK,            ibrahim isik",
            "ibrahim ışık,            ibrahim isik",
            "'  Ahmet   Yılmaz  ',    ahmet yilmaz",
            "Öznur Gündoğdu,          oznur gundogdu",
            "Kâmil Hâkî,              kamil haki",
            "Yıldız Nakliyat Ltd.,    yildiz nakliyat ltd.",
            "34 ABC 123,              34 abc 123" })
    void fold_ignoresCaseAndTurkishLetters(String text, String folded) {
        assertThat(SearchText.fold(text)).isEqualTo(folded);
    }

    @Test
    void fold_ofNothing_isEmpty() {
        assertThat(SearchText.fold(null)).isEmpty();
        assertThat(SearchText.fold("   ")).isEmpty();
    }

    @Test
    void escapeLike_makesWildcardsLiteral() {
        assertThat(SearchText.escapeLike("%50_indirim\\")).isEqualTo("\\%50\\_indirim\\\\");
        assertThat(SearchText.escapeLike("ahmet")).isEqualTo("ahmet");
    }

}
