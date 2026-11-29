package app.shop.web;

import java.util.UUID;

/**
 * Formların taşıdığı istek kimliği (tekrar koruması). Form açılırken üretilir, gizli
 * alanla geri gelir ve kayıtla birlikte saklanır; aynı kimlikle ikinci kayıt yazılmaz.
 */
public final class RequestIds {

    private RequestIds() {
    }

    /**
     * Formdan gelen kimliği okur. Kimlik yoksa ya da bozuksa (elle hazırlanmış istek)
     * yenisi üretilir; o istek için tekrar koruması olmaz ama kayıt engellenmez.
     */
    public static UUID parse(String value) {
        if (value == null) {
            return UUID.randomUUID();
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException ex) {
            return UUID.randomUUID();
        }
    }

}
