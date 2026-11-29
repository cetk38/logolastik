package app.shop.product;

/** Hizmet türündeki üründe stok tutulmaz; stok hareketi yazılamaz. */
public class StockNotTrackedException extends RuntimeException {

    public StockNotTrackedException(Product product) {
        super("Hizmet türünde stok tutulmaz: " + product.getName());
    }

}
