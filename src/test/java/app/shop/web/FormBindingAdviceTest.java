package app.shop.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class FormBindingAdviceTest {

    @Test
    void trimsSurroundingWhitespace_includingUnicodeSpaces() {
        assertThat(FormBindingAdvice.clean("  Hasan Öztürk \t")).isEqualTo("Hasan Öztürk");
        assertThat(FormBindingAdvice.clean(" Hasan ")).isEqualTo("Hasan");
    }

    @Test
    void inputThatOnlyLooksEmpty_becomesNull() {
        assertThat(FormBindingAdvice.clean(null)).isNull();
        assertThat(FormBindingAdvice.clean("")).isNull();
        assertThat(FormBindingAdvice.clean("   ")).isNull();
        assertThat(FormBindingAdvice.clean("  ​﻿")).isNull();
        assertThat(FormBindingAdvice.clean("\u0000")).isNull();
    }

    @Test
    void removesInvisibleAndControlCharacters_butKeepsLineBreaks() {
        assertThat(FormBindingAdvice.clean("Ha\u0000san​ Öz\u0007türk")).isEqualTo("Hasan Öztürk");
        assertThat(FormBindingAdvice.clean("birinci satır\nikinci satır")).isEqualTo("birinci satır\nikinci satır");
    }

    @Test
    void keepsInnerSpacesAndTurkishLetters() {
        assertThat(FormBindingAdvice.clean("Şükrü  Çağlar")).isEqualTo("Şükrü  Çağlar");
    }

}
