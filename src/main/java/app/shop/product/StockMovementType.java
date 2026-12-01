package app.shop.product;

public enum StockMovementType {

    PURCHASE("Stok girişi"),

    SALE("Satış"),

    SALE_CANCEL("Satış iptali"),

    /** Sayım düzeltmesi ya da açılış stoğu. */
    ADJUSTMENT("Düzeltme"),

    /** Alış faturası iptal edildi: alışla giren adet geri düşer. */
    PURCHASE_CANCEL("Alış iptali");

    private final String label;

    StockMovementType(String label) {
        this.label = label;
    }

    /** Ekranda görünen Türkçe ad. */
    public String label() {
        return label;
    }

}
