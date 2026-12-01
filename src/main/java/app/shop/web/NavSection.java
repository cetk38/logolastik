package app.shop.web;

/**
 * Menüde vurgulanacak bölüm; isteğin adresinden bulunur (bkz. {@link CurrentShopAdvice}).
 * Şablon {@code nav} model özniteliğini menü öğesinin adıyla karşılaştırır.
 */
public enum NavSection {
    HOME,
    SALES,
    CUSTOMERS,
    DEBTS,
    STOCK,
    TIRE_HOTEL,
    REPORT,
    STAFF,
    PURCHASES,
    SUPPLIERS,
    PASSWORD,
    ADMIN_SHOPS,
    ADMIN_NEW_SHOP;

    /** Bağlam yolu çıkarılmış istek adresine göre bölüm; menüde karşılığı yoksa {@code null}. */
    public static NavSection of(String path) {
        if (path == null || path.isEmpty() || path.equals("/")) {
            return HOME;
        }
        if (path.equals("/yonetim/dukkanlar/yeni")) {
            return ADMIN_NEW_SHOP;
        }
        if (under(path, "/yonetim")) {
            return ADMIN_SHOPS;
        }
        if (under(path, "/satislar") || under(path, "/satis")) {
            return SALES;
        }
        if (under(path, "/musteriler") || under(path, "/araclar") || under(path, "/tahsilatlar")) {
            return CUSTOMERS;
        }
        if (under(path, "/veresiye")) {
            return DEBTS;
        }
        if (under(path, "/stok")) {
            return STOCK;
        }
        if (under(path, "/lastik-oteli") || under(path, "/e")) {
            return TIRE_HOTEL;
        }
        if (under(path, "/rapor")) {
            return REPORT;
        }
        if (under(path, "/calisanlar")) {
            return STAFF;
        }
        if (under(path, "/alislar") || under(path, "/alis")) {
            return PURCHASES;
        }
        if (under(path, "/tedarikciler") || under(path, "/tedarikci-odemeleri")) {
            return SUPPLIERS;
        }
        if (under(path, "/parola")) {
            return PASSWORD;
        }
        return null;
    }

    /** {@code /stok} ve {@code /stok/12} evet; {@code /stokcu} hayır. */
    private static boolean under(String path, String prefix) {
        return path.equals(prefix) || path.startsWith(prefix + "/");
    }
}
