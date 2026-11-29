package app.shop.product;

public enum ProductKind {

    TIRE("Lastik"),

    /** Hizmet (ör. balans, montaj): stok tutulmaz. */
    SERVICE("Hizmet"),

    OTHER("Diğer");

    private final String label;

    ProductKind(String label) {
        this.label = label;
    }

    /** Ekranda görünen Türkçe ad. */
    public String label() {
        return label;
    }

}
