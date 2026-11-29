package app.shop.vehicle;

/**
 * Araç bilgileri. Plaka saklama biçimindedir (bkz. {@link Plate#normalize}); boş
 * alanlar {@code null} gelir.
 */
public record VehicleData(String plate, String description, String tireSize, String note) {
}
