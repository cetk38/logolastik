package app.shop.payment;

public enum PaymentMethod {

    CASH("Nakit"),

    CARD("Kart"),

    /** Havale ya da EFT. */
    TRANSFER("Havale");

    private final String label;

    PaymentMethod(String label) {
        this.label = label;
    }

    /** Ekranda görünen Türkçe ad. */
    public String label() {
        return label;
    }

}
