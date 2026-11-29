package app.shop.web.stock;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import app.shop.common.Money;
import app.shop.product.Product;
import app.shop.product.ProductData;
import app.shop.product.ProductKind;
import app.shop.tire.Season;
import app.shop.tire.TireData;
import app.shop.tire.TireService;
import app.shop.tire.TireSize;
import app.shop.tire.TireSpec;
import app.shop.web.RequestIds;

import org.springframework.validation.Errors;

/**
 * Ürün formu (yeni ürün ve düzenleme). Lastikte ad yazılmaz; marka, desen ve ebattan
 * üretilir. Sayı ve para alanları metin olarak alınır ki hata iletileri Türkçe ve
 * anlaşılır olsun.
 */
public class ProductForm {

    static final int MAX_QUANTITY = 100_000;
    private static final BigDecimal MAX_VAT_RATE = new BigDecimal("100");

    /** Yalnızca yeni üründe seçilir; düzenlemede ürünün türü kullanılır. */
    private ProductKind kind = ProductKind.TIRE;

    // Lastik
    private String brand;
    private String pattern;
    private String size;
    private String loadIndex;
    private String speedIndex;
    private Season season;

    // Hizmet ve diğer ürünler
    private String name;

    // Ortak
    private String salePrice;
    private String vatRate = "20";
    private String purchasePrice;
    private String minQuantity = "0";
    private String shelfCode;

    /** Yalnızca yeni üründe: rafta şu an kaç adet var. */
    private String openingQuantity = "0";

    /** Yalnızca düzenlemede. */
    private boolean active = true;

    /** Yalnızca yeni üründe: tekrar koruması için formun istek kimliği. */
    private String requestId;

    public static ProductForm from(Product product, TireSpec tire) {
        ProductForm form = new ProductForm();
        form.kind = product.getKind();
        form.name = product.getName();
        form.brand = product.getBrand();
        form.salePrice = Money.formatPlain(product.getSalePriceGross());
        form.vatRate = product.getVatRate().stripTrailingZeros().toPlainString().replace('.', ',');
        form.purchasePrice = product.getPurchasePriceGross() == null ? null
                : Money.formatPlain(product.getPurchasePriceGross());
        form.minQuantity = Integer.toString(product.getMinQuantity());
        form.shelfCode = product.getShelfCode();
        form.active = product.isActive();
        if (tire != null) {
            form.pattern = tire.getPattern();
            form.size = tire.getSize().format();
            form.loadIndex = tire.getLoadIndex();
            form.speedIndex = tire.getSpeedIndex();
            form.season = tire.getSeason();
        }
        return form;
    }

    /** @param creating yeni ürün mü (açılış adedi yalnızca o zaman denetlenir) */
    public void validate(Errors errors, boolean creating) {
        if (kind == null) {
            errors.rejectValue("kind", "required", "Ürün türünü seçin");
            return;
        }
        if (kind == ProductKind.TIRE) {
            required(errors, "brand", brand, "Marka boş olamaz", 60, "Marka en fazla 60 karakter olabilir");
            tooLong(errors, "pattern", pattern, 60, "Desen en fazla 60 karakter olabilir");
            tooLong(errors, "loadIndex", loadIndex, 10, "Yük endeksi en fazla 10 karakter olabilir");
            tooLong(errors, "speedIndex", speedIndex, 3, "Hız endeksi en fazla 3 karakter olabilir");
            if (size == null) {
                errors.rejectValue("size", "required", "Ebat boş olamaz");
            } else if (TireSize.parse(size).isEmpty()) {
                errors.rejectValue("size", "invalid", "Ebat tanınmadı. Şöyle yazın: 205/55 R16");
            }
            if (season == null) {
                errors.rejectValue("season", "required", "Mevsimi seçin");
            }
        } else {
            required(errors, "name", name, "Ad boş olamaz", 120, "Ad en fazla 120 karakter olabilir");
            if (kind != ProductKind.SERVICE) {
                // Hizmette marka alanı yoktur ve kaydedilmez; gizli alan yüzünden kayıt reddedilmesin.
                tooLong(errors, "brand", brand, 60, "Marka en fazla 60 karakter olabilir");
            }
        }

        if (salePrice == null) {
            errors.rejectValue("salePrice", "required", "Satış fiyatı boş olamaz");
        } else if (Money.parse(salePrice).isEmpty()) {
            errors.rejectValue("salePrice", "invalid", "Satış fiyatını rakamla yazın, ör. 3.250 ya da 3.250,50");
        }
        if (parseVatRate().isEmpty()) {
            errors.rejectValue("vatRate", "invalid", "KDV oranı 0 ile 100 arasında olmalı, ör. 20");
        }
        if (purchasePrice != null && Money.parse(purchasePrice).isEmpty()) {
            errors.rejectValue("purchasePrice", "invalid", "Alış fiyatını rakamla yazın, ör. 2.800 ya da 2.800,50");
        }
        if (kind != ProductKind.SERVICE) {
            tooLong(errors, "shelfCode", shelfCode, 30, "Raf kodu en fazla 30 karakter olabilir");
            if (wholeNumber(minQuantity).isEmpty()) {
                errors.rejectValue("minQuantity", "invalid", "Asgari adet 0 ile 100.000 arasında bir sayı olmalı");
            }
            if (creating && wholeNumber(openingQuantity).isEmpty()) {
                errors.rejectValue("openingQuantity", "invalid", "Adet 0 ile 100.000 arasında bir sayı olmalı");
            }
        }
    }

    public ProductData toProductData() {
        boolean service = kind == ProductKind.SERVICE;
        String productName = kind == ProductKind.TIRE ? TireService.productName(brand, tireData()) : name;
        return new ProductData(kind, productName, service ? null : brand,
                Money.parse(salePrice).orElseThrow(), parseVatRate().orElseThrow(),
                purchasePrice == null ? null : Money.parse(purchasePrice).orElseThrow(),
                service ? 0 : wholeNumber(minQuantity).orElseThrow(), service ? null : shelfCode);
    }

    /** Ürün lastikse lastik bilgileri. */
    public Optional<TireData> toTireData() {
        return kind == ProductKind.TIRE ? Optional.of(tireData()) : Optional.empty();
    }

    /** Açılış adedi; hizmette her zaman 0. */
    public int openingQuantityValue() {
        return kind == ProductKind.SERVICE ? 0 : wholeNumber(openingQuantity).orElseThrow();
    }

    private TireData tireData() {
        // Hız endeksi harftir (H, V, W); ekranda büyük görünür, öyle de saklanır.
        String speed = speedIndex == null ? null : speedIndex.toUpperCase(Locale.ROOT);
        return new TireData(pattern, TireSize.parse(size).orElseThrow(), loadIndex, speed, season);
    }

    /** Formun istek kimliği; yoksa ya da bozuksa yenisi üretilir. */
    public UUID requestIdValue() {
        return RequestIds.parse(requestId);
    }

    private Optional<BigDecimal> parseVatRate() {
        if (vatRate == null) {
            return Optional.empty();
        }
        return Money.parse(vatRate.replace("%", "")).filter(rate -> rate.compareTo(MAX_VAT_RATE) <= 0);
    }

    /** 0 ile {@link #MAX_QUANTITY} arasında tam sayı; boş alan 0 sayılır. */
    static Optional<Integer> wholeNumber(String text) {
        if (text == null) {
            return Optional.of(0);
        }
        if (!text.matches("[0-9]{1,6}")) {
            return Optional.empty();
        }
        int value = Integer.parseInt(text);
        return value <= MAX_QUANTITY ? Optional.of(value) : Optional.empty();
    }

    private static void required(Errors errors, String field, String value, String emptyMessage, int max,
            String tooLongMessage) {
        if (value == null) {
            errors.rejectValue(field, "required", emptyMessage);
        } else {
            tooLong(errors, field, value, max, tooLongMessage);
        }
    }

    private static void tooLong(Errors errors, String field, String value, int max, String message) {
        if (value != null && value.length() > max) {
            errors.rejectValue(field, "tooLong", message);
        }
    }

    public ProductKind getKind() {
        return kind;
    }

    public void setKind(ProductKind kind) {
        this.kind = kind;
    }

    public String getBrand() {
        return brand;
    }

    public void setBrand(String brand) {
        this.brand = brand;
    }

    public String getPattern() {
        return pattern;
    }

    public void setPattern(String pattern) {
        this.pattern = pattern;
    }

    public String getSize() {
        return size;
    }

    public void setSize(String size) {
        this.size = size;
    }

    public String getLoadIndex() {
        return loadIndex;
    }

    public void setLoadIndex(String loadIndex) {
        this.loadIndex = loadIndex;
    }

    public String getSpeedIndex() {
        return speedIndex;
    }

    public void setSpeedIndex(String speedIndex) {
        this.speedIndex = speedIndex;
    }

    public Season getSeason() {
        return season;
    }

    public void setSeason(Season season) {
        this.season = season;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getSalePrice() {
        return salePrice;
    }

    public void setSalePrice(String salePrice) {
        this.salePrice = salePrice;
    }

    public String getVatRate() {
        return vatRate;
    }

    public void setVatRate(String vatRate) {
        this.vatRate = vatRate;
    }

    public String getPurchasePrice() {
        return purchasePrice;
    }

    public void setPurchasePrice(String purchasePrice) {
        this.purchasePrice = purchasePrice;
    }

    public String getMinQuantity() {
        return minQuantity;
    }

    public void setMinQuantity(String minQuantity) {
        this.minQuantity = minQuantity;
    }

    public String getShelfCode() {
        return shelfCode;
    }

    public void setShelfCode(String shelfCode) {
        this.shelfCode = shelfCode;
    }

    public String getOpeningQuantity() {
        return openingQuantity;
    }

    public void setOpeningQuantity(String openingQuantity) {
        this.openingQuantity = openingQuantity;
    }

    public boolean isActive() {
        return active;
    }

    public String getRequestId() {
        return requestId;
    }

    public void setRequestId(String requestId) {
        this.requestId = requestId;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

}
