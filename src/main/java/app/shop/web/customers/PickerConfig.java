package app.shop.web.customers;

/**
 * Müşteri seçim parçasının ({@code fragments/musteri-secimi}) bağlandığı form.
 *
 * @param formId parçanın içinde bulunduğu formun {@code id} değeri (htmx hedefi)
 * @param updateUrl formu değiştiren düğmelerin gönderdiği adres (ör. {@code /satis/yeni/guncelle})
 * @param searchUrl müşteri kutusuna yazdıkça sonuçların istendiği adres
 * @param vehicleRequired araç zorunlu mu; doğruysa araçsız seçilen müşteriye plaka sorulur
 */
public record PickerConfig(String formId, String updateUrl, String searchUrl, boolean vehicleRequired) {
}
