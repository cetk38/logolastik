package app.shop.tire;

/** Lastiğin mevsimi. */
public enum Season {

    SUMMER("Yaz"),

    WINTER("Kış"),

    ALL_SEASON("4 Mevsim");

    private final String label;

    Season(String label) {
        this.label = label;
    }

    /** Ekranda gösterilen ad, ör. {@code Kış}. */
    public String label() {
        return label;
    }

}
