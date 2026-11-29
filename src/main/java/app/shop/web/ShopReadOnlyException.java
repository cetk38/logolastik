package app.shop.web;

/** Dükkân salt okunur (askıda ya da abonelik süresi geçmiş): yeni kayıt girilemez. */
class ShopReadOnlyException extends RuntimeException {

    ShopReadOnlyException() {
        super("Dükkân salt okunur");
    }

}
