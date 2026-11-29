package app.shop.web.customers;

/**
 * Formda seçili müşteri ve (seçildiyse) aracı; ekranda gösterilir.
 *
 * @param vehicleId seçili araç; müşteri araçsız seçildiyse {@code null}
 * @param plate saklama biçiminde plaka; araç seçilmediyse {@code null}
 */
public record ChosenCustomer(long id, String name, String phone, Long vehicleId, String plate) {
}
