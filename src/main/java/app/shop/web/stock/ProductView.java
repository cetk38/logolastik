package app.shop.web.stock;

import java.math.BigDecimal;

import app.shop.product.Product;
import app.shop.product.ProductKind;

/**
 * Ürünün stok ekranlarında gösterilen hâli. Şablonlara varlığın kendisi değil bu kayıt
 * verilir; böylece çalışanın görmemesi gereken alış fiyatı sayfanın modeline hiç girmez.
 *
 * @param purchasePriceGross son alış fiyatı; yalnızca dükkân sahibi için dolu
 */
public record ProductView(long id, String name, ProductKind kind, boolean active, boolean tracksStock, int quantity,
        boolean low, int minQuantity, String shelfCode, BigDecimal salePriceGross, BigDecimal vatRate,
        BigDecimal purchasePriceGross) {

    /** @param owner sayfayı dükkân sahibi mi açıyor */
    public static ProductView of(Product product, boolean owner) {
        return new ProductView(product.getId(), product.getName(), product.getKind(), product.isActive(),
                product.tracksStock(), product.getQuantity(), product.isLow(), product.getMinQuantity(),
                product.getShelfCode(), product.getSalePriceGross(), product.getVatRate(),
                owner ? product.getPurchasePriceGross() : null);
    }

}
