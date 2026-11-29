package app.shop.web.stock;

import java.math.BigDecimal;
import java.time.Instant;

import app.shop.product.StockMovement;

/**
 * Stok hareketinin ekranda gösterilen hâli. Varlık yerine düz alanlar taşır; birim alış
 * fiyatı çalışanın modeline hiç girmez.
 *
 * @param createdByName hareketi yazan kullanıcının adı
 * @param unitCostGross birim alış fiyatı; yalnızca dükkân sahibi için dolu
 */
public record MovementView(String typeLabel, int quantity, Instant createdAt, String createdByName, String note,
        BigDecimal unitCostGross) {

    /** @param owner sayfayı dükkân sahibi mi açıyor */
    public static MovementView of(StockMovement movement, String createdByName, boolean owner) {
        return new MovementView(movement.getType().label(), movement.getQuantity(), movement.getCreatedAt(),
                createdByName, movement.getNote(), owner ? movement.getUnitCostGross() : null);
    }

}
