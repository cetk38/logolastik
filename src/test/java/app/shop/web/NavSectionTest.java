package app.shop.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Menüde vurgulanan bölüm, isteğin adresinden bulunur. */
class NavSectionTest {

    @ParameterizedTest
    @CsvSource({
            "/, HOME",
            "'', HOME",
            "/satislar, SALES",
            "/satislar/12, SALES",
            "/satislar/12/iptal, SALES",
            "/satis/yeni, SALES",
            "/musteriler, CUSTOMERS",
            "/musteriler/5/tahsilat, CUSTOMERS",
            "/araclar/3/duzenle, CUSTOMERS",
            "/tahsilatlar/9/iptal, CUSTOMERS",
            "/veresiye, DEBTS",
            "/stok, STOCK",
            "/stok/7/giris, STOCK",
            "/lastik-oteli, TIRE_HOTEL",
            "/lastik-oteli/4/etiket, TIRE_HOTEL",
            "/e/abc123, TIRE_HOTEL",
            "/rapor/gun-sonu, REPORT",
            "/calisanlar, STAFF",
            "/calisanlar/yeni, STAFF",
            "/alislar, PURCHASES",
            "/alislar/4/iptal, PURCHASES",
            "/alis/yeni, PURCHASES",
            "/tedarikciler, SUPPLIERS",
            "/tedarikciler/3/odeme, SUPPLIERS",
            "/tedarikci-odemeleri/5/iptal, SUPPLIERS",
            "/parola, PASSWORD",
            "/yonetim, ADMIN_SHOPS",
            "/yonetim/dukkanlar/3, ADMIN_SHOPS",
            "/yonetim/dukkanlar/yeni, ADMIN_NEW_SHOP",
    })
    void sectionFromPath(String path, NavSection expected) {
        assertThat(NavSection.of(path)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({ "/stokcu", "/satislarim", "/giris", "/denetim/plaka", "/error", "/eski", "/alisveris" })
    void pathsOutsideTheMenu_haveNoSection(String path) {
        assertThat(NavSection.of(path)).isNull();
    }

}
