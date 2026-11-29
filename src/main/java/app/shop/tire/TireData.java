package app.shop.tire;

/** Lastik bilgileri; boş alanlar {@code null} gelir. Ebat ve mevsim zorunludur. */
public record TireData(String pattern, TireSize size, String loadIndex, String speedIndex, Season season) {
}
