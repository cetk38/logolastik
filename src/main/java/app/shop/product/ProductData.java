package app.shop.product;

import java.math.BigDecimal;

/**
 * Ürün bilgileri. Fiyatlar KDV dahildir; boş alanlar {@code null} gelir.
 *
 * @param kind yalnızca yeni kayıtta kullanılır; ürünün türü sonradan değişmez
 */
public record ProductData(ProductKind kind, String name, String brand, BigDecimal salePriceGross,
        BigDecimal vatRate, BigDecimal purchasePriceGross, int minQuantity, String shelfCode) {
}
