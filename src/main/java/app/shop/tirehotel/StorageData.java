package app.shop.tirehotel;

import java.math.BigDecimal;

import app.shop.tire.Season;

/**
 * Emanetin bilgileri (müşteri ve araç dışında). Değerler ekranda denetlenmiş ve saklama
 * biçimine getirilmiş olarak gelir (bkz. {@link ShelfCodes}).
 *
 * @param shelfCode büyük harfli raf kodu (ör. "A-12")
 * @param tireSize tanınan ebat "205/55 R16" biçiminde, tanınmayan yazıldığı gibi
 * @param brand isteğe bağlı
 * @param quantity 1-10 arası lastik adedi
 * @param treadDepthMm isteğe bağlı diş derinliği (mm, bir ondalık)
 * @param note isteğe bağlı
 */
public record StorageData(String shelfCode, String tireSize, String brand, Season season, int quantity,
        boolean withRims, BigDecimal treadDepthMm, String note) {
}
