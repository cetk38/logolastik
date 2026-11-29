package app.shop.web;

import java.net.URI;

import jakarta.servlet.http.HttpServletRequest;

/** htmx isteklerini tanımak için yardımcılar. */
public final class Htmx {

    public static final String REQUEST_HEADER = "HX-Request";

    private Htmx() {
    }

    public static boolean isHtmxRequest(HttpServletRequest request) {
        return request.getHeader(REQUEST_HEADER) != null;
    }

    /**
     * htmx isteğinin atıldığı sayfanın adresi (yol ve sorgu). Oturum bittiğinde tarayıcıyı
     * bu sayfaya yeniden göndermek için kullanılır; sayfa da girişe yönlendirir ve girişten
     * sonra kullanıcı kaldığı yere döner.
     *
     * <p>Değer istekten geldiği için yalnızca bu sitedeki bir yol kabul edilir; başka bir
     * siteye yönlendirme yapılamaz.
     *
     * @return {@code HX-Current-URL} başlığındaki yol; yoksa ya da güvenli değilse {@code fallback}
     */
    public static String currentPage(HttpServletRequest request, String fallback) {
        String current = request.getHeader("HX-Current-URL");
        if (current == null) {
            return fallback;
        }
        try {
            URI uri = URI.create(current);
            String path = uri.getRawPath();
            if (path == null || !path.startsWith("/") || path.startsWith("//") || path.contains("\\")) {
                return fallback;
            }
            return uri.getRawQuery() == null ? path : path + "?" + uri.getRawQuery();
        } catch (IllegalArgumentException ex) {
            return fallback;
        }
    }

    /**
     * İstek sayfanın yalnızca bir parçasını mı istiyor? htmx geri tuşuyla sayfayı geri
     * yüklerken de istek atar; o durumda parça değil tam sayfa döndürülmelidir.
     */
    public static boolean wantsFragment(HttpServletRequest request) {
        return isHtmxRequest(request) && request.getHeader("HX-History-Restore-Request") == null;
    }

}
