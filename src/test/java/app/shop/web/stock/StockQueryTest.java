package app.shop.web.stock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;

import app.shop.tire.Season;
import app.shop.tire.TireSize;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class StockQueryTest {

    private static final TireSize SIZE_205_55_16 = new TireSize(205, 55, new BigDecimal("16"));

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = { "", "   ", " , . " })
    void nothingTyped_isAnEmptyQuery(String text) {
        StockQuery query = StockQuery.parse(text);

        assertThat(query.isEmpty()).isTrue();
        assertThat(query.size()).isNull();
        assertThat(query.season()).isNull();
        assertThat(query.terms()).isEmpty();
    }

    /** Tarifteki dört yazım, arama kutusunda da aynı ebadı verir. */
    @ParameterizedTest
    @ValueSource(strings = { "2055516", "205 55 16", "205/55 R16", "205/55r16" })
    void theFourSpellingsInTheSpec_searchForTheSameSize(String text) {
        StockQuery query = StockQuery.parse(text);

        assertThat(query.size()).isEqualTo(SIZE_205_55_16);
        assertThat(query.season()).isNull();
        assertThat(query.terms()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "2055516 kış",
            "205 55 16 kış",
            "205/55 R16 KIŞ",
            "kış 205/55r16",
            "2055516 kis",
            "2055516 kışlık",
            "205/55 R16C kislik" })
    void wordNextToTheSize_filtersBySeason(String text) {
        StockQuery query = StockQuery.parse(text);

        assertThat(query.size()).isEqualTo(SIZE_205_55_16);
        assertThat(query.season()).isEqualTo(Season.WINTER);
        assertThat(query.terms()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
            "kış,           WINTER",
            "KIŞLIK,        WINTER",
            "yaz,           SUMMER",
            "Yazlık,        SUMMER",
            "yazlik,        SUMMER",
            "4 mevsim,      ALL_SEASON",
            "4mevsim,       ALL_SEASON",
            "dört mevsim,   ALL_SEASON",
            "dort mevsim,   ALL_SEASON",
            "Dörtmevsim,    ALL_SEASON" })
    void seasonWords_areRecognisedWithoutASize(String text, Season season) {
        StockQuery query = StockQuery.parse(text);

        assertThat(query.season()).isEqualTo(season);
        assertThat(query.size()).isNull();
        assertThat(query.terms()).isEmpty();
    }

    @Test
    void seasonWords_countOnlyAsWholeWords() {
        assertThat(StockQuery.parse("beyaz jant")).isEqualTo(new StockQuery(null, null, List.of("beyaz", "jant")));
        assertThat(StockQuery.parse("yazıcı")).isEqualTo(new StockQuery(null, null, List.of("yazici")));
        assertThat(StockQuery.parse("mevsim")).isEqualTo(new StockQuery(null, null, List.of("mevsim")));
        assertThat(StockQuery.parse("4 jant")).isEqualTo(new StockQuery(null, null, List.of("4", "jant")));
    }

    @Test
    void firstSeasonWordWins_andTheOthersAreDropped() {
        StockQuery query = StockQuery.parse("kış yaz 4 mevsim lassa");

        assertThat(query.season()).isEqualTo(Season.WINTER);
        assertThat(query.terms()).containsExactly("lassa");
    }

    @Test
    void otherWords_becomeFoldedTermsInOrderWithoutDuplicates() {
        assertThat(StockQuery.parse("2055516 Michelin KIŞ"))
                .isEqualTo(new StockQuery(SIZE_205_55_16, Season.WINTER, "kis", List.of("michelin")));
        assertThat(StockQuery.parse("michelin 205/55 R16"))
                .isEqualTo(new StockQuery(SIZE_205_55_16, null, List.of("michelin")));
        assertThat(StockQuery.parse("Lassa snoways")).isEqualTo(new StockQuery(null, null, List.of("lassa", "snoways")));
        assertThat(StockQuery.parse("balans")).isEqualTo(new StockQuery(null, null, List.of("balans")));
        assertThat(StockQuery.parse("Şükrü  ÇAĞLAR şükrü")).isEqualTo(new StockQuery(null, null, List.of("sukru", "caglar")));
        assertThat(StockQuery.parse("michelin, pilot.")).isEqualTo(new StockQuery(null, null, List.of("michelin", "pilot")));
    }

    @ParameterizedTest
    @ValueSource(strings = { "12055516", "a2055516", "2055516a1", "205551", "205/55" })
    void digitsGluedToOtherCharacters_orIncompleteSizes_areNotASize(String text) {
        assertThat(StockQuery.parse(text).size()).isNull();
    }

    @Test
    void longestSpellingOfTheSizeIsUsed() {
        StockQuery query = StockQuery.parse("315/80 R22,5 kamyon");

        assertThat(query.size()).isEqualTo(new TireSize(315, 80, new BigDecimal("22.5")));
        assertThat(query.terms()).containsExactly("kamyon");
    }

    @Test
    void sizeAfterAFourSeasonWord_isStillFound() {
        StockQuery query = StockQuery.parse("4 mevsim 205/55 R16 lassa");

        assertThat(query).isEqualTo(new StockQuery(SIZE_205_55_16, Season.ALL_SEASON, "4 mevsim", List.of("lassa")));
    }

    @ParameterizedTest
    @CsvSource({
            "kış,              kis",
            "KIŞLIK lastik,    kislik",
            "yazlık,           yazlik",
            "4 mevsim,         4 mevsim",
            "Dört Mevsim,      dort mevsim",
            "4mevsim,          4mevsim" })
    void wordThatGaveTheSeason_isKept_soItCanAlsoBeSearchedInNames(String text, String seasonWord) {
        assertThat(StockQuery.parse(text).seasonWord()).isEqualTo(seasonWord);
    }

    @Test
    void withoutASeason_thereIsNoSeasonWord() {
        assertThat(StockQuery.parse("lassa 2055516").seasonWord()).isNull();
        assertThat(StockQuery.parse(null).seasonWord()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = { "20555R16", "20555r16", "20555ZR16", "205.55.16", "205,55,16", "20555R16 lassa" })
    void moreSpellingsOfTheSize_areFoundInTheSearchBox(String text) {
        assertThat(StockQuery.parse(text).size()).isEqualTo(SIZE_205_55_16);
    }

    @Test
    void onlyTheFirstEightWords_areSearched() {
        StockQuery query = StockQuery.parse("a1 a2 a3 a4 a5 a6 a7 a8 a9 a10 a11");

        assertThat(query.terms()).containsExactly("a1", "a2", "a3", "a4", "a5", "a6", "a7", "a8");
    }

    @Test
    void terms_cannotBeChanged() {
        StockQuery query = StockQuery.parse("lassa");

        assertThatThrownBy(() -> query.terms().add("michelin")).isInstanceOf(UnsupportedOperationException.class);
    }

}
