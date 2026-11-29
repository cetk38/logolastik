package app.shop.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.mock.web.MockHttpServletRequest;

class HtmxTest {

    private static final String FALLBACK = "/giris";

    @ParameterizedTest
    @CsvSource({
            "http://localhost:8080/musteriler/yeni,          /musteriler/yeni",
            "https://dukkan.example/musteriler?q=34%20abc,   /musteriler?q=34%20abc",
            "http://localhost:8080/,                         /",
            "/araclar/5/duzenle,                             /araclar/5/duzenle",
            // Başka bir sitenin adresi gelse bile yalnızca yol alınır; yönlendirme bu sitede kalır.
            "//kotu.example/sayfa,                           /sayfa",
            "https://kotu.example/musteriler,                /musteriler" })
    void currentPage_isThePathAndQueryOfThePageThatSentTheRequest(String header, String expected) {
        assertThat(Htmx.currentPage(requestFrom(header), FALLBACK)).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "http://kotu.example//kotu.example/sayfa",   // yol "//..." ile başlar: başka siteye gider
            "http://localhost:8080/\\kotu.example",
            "javascript:alert(1)",
            "mailto:biri@example.com",
            "adres degil %%%",
            "" })
    void currentPage_neverPointsOutsideThisSite(String header) {
        assertThat(Htmx.currentPage(requestFrom(header), FALLBACK)).isEqualTo(FALLBACK);
    }

    @Test
    void currentPage_withoutHeader_isTheFallback() {
        assertThat(Htmx.currentPage(new MockHttpServletRequest(), FALLBACK)).isEqualTo(FALLBACK);
    }

    @Test
    void fragmentIsWanted_forHtmxRequests_exceptHistoryRestore() {
        MockHttpServletRequest plain = new MockHttpServletRequest();
        MockHttpServletRequest htmx = new MockHttpServletRequest();
        htmx.addHeader("HX-Request", "true");
        MockHttpServletRequest restore = new MockHttpServletRequest();
        restore.addHeader("HX-Request", "true");
        restore.addHeader("HX-History-Restore-Request", "true");

        assertThat(Htmx.wantsFragment(plain)).isFalse();
        assertThat(Htmx.wantsFragment(htmx)).isTrue();
        assertThat(Htmx.wantsFragment(restore)).isFalse();
    }

    private static MockHttpServletRequest requestFrom(String currentUrl) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("HX-Current-URL", currentUrl);
        return request;
    }

}
