package app.shop.web.customers;

/**
 * Müşteri seçimindeki (yeni satış, yeni emanet) aramanın bir sonucu. Her araç ayrı bir satırdır
 * (seçilince müşterisiyle birlikte gelir); müşteri ayrıca araçsız da seçilebilir.
 *
 * @param vehicleId araç satırıysa dolu; müşterinin araçsız seçildiği satırda {@code null}
 * @param plate saklama biçiminde plaka; araç satırı değilse {@code null}
 */
public record CustomerHit(long customerId, String name, String phone, Long vehicleId, String plate) {
}
