package app.shop.web.tirehotel;

import io.nayuki.qrcodegen.QrCode;

/**
 * Metni QR koduna çevirip sayfaya gömülecek SVG olarak verir. QR sunucuda üretilir; dışarıya
 * istek gitmez, görüntü dosyası tutulmaz.
 */
public final class QrSvg {

    /** QR çevresindeki boşluk (modül sayısı); okuyucuların sağlıklı okuması için en az 4 önerilir. */
    private static final int QUIET_ZONE = 4;

    private QrSvg() {
    }

    /**
     * @param text QR'a yazılacak metin (ör. etiket adresi)
     * @param title ekran okuyucu için açıklama
     * @return {@code <svg>} öğesi; boyutu kapsayan öğeye göre ayarlanır (CSS ile)
     */
    public static String render(String text, String title) {
        // Orta düzey hata düzeltme: etiket biraz yıpransa da okunur.
        QrCode qr = QrCode.encodeText(text, QrCode.Ecc.MEDIUM);
        int size = qr.size + QUIET_ZONE * 2;
        StringBuilder path = new StringBuilder();
        for (int y = 0; y < qr.size; y++) {
            for (int x = 0; x < qr.size; x++) {
                if (qr.getModule(x, y)) {
                    path.append('M').append(x + QUIET_ZONE).append(',').append(y + QUIET_ZONE).append("h1v1h-1z");
                }
            }
        }
        return """
                <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 %d %d" role="img" \
                shape-rendering="crispEdges"><title>%s</title>\
                <rect width="100%%" height="100%%" fill="#fff"/><path d="%s" fill="#000"/></svg>"""
                .formatted(size, size, escape(title), path);
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

}
