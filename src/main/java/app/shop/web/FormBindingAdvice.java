package app.shop.web;

import java.beans.PropertyEditorSupport;
import java.io.IOException;
import java.util.regex.Pattern;

import jakarta.servlet.http.HttpServletResponse;

import org.springframework.beans.InvalidPropertyException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.InitBinder;

/**
 * Formdan ve adres parametrelerinden gelen her metni temizler: görünmeyen karakterleri
 * atar, baştaki ve sondaki boşlukları siler, boş kalan değeri {@code null} yapar.
 * Böylece "boş olamaz" denetimleri yalnızca boşluktan oluşan girdiyi de yakalar.
 */
@ControllerAdvice(basePackages = "app.shop")
class FormBindingAdvice {

    /**
     * Denetim karakterleri (satır sonu ve sekme dışında) ve sıfır genişlikli karakterler.
     * NUL karakteri PostgreSQL'de metin olarak saklanamaz; burada atılmazsa kayıt hata verir.
     */
    private static final Pattern INVISIBLE = Pattern.compile("[\\p{Cc}&&[^\\n\\r\\t]]|[\\u200B-\\u200D\\u2060\\uFEFF]");

    @InitBinder
    void cleanStrings(WebDataBinder binder) {
        binder.registerCustomEditor(String.class, new PropertyEditorSupport() {
            @Override
            public void setAsText(String text) {
                setValue(clean(text));
            }

            @Override
            public String getAsText() {
                Object value = getValue();
                return value == null ? "" : value.toString();
            }
        });
    }

    /**
     * Elle bozulmuş form: alan adı forma bağlanamıyor (ör. olmayan liste dizini,
     * {@code lines[1000].productId}). Sunucu hatası değil, geçersiz istektir (400).
     */
    @ExceptionHandler(InvalidPropertyException.class)
    void malformedForm(HttpServletResponse response) throws IOException {
        response.sendError(HttpStatus.BAD_REQUEST.value());
    }

    static String clean(String text) {
        if (text == null) {
            return null;
        }
        // Bölünemez boşluk (U+00A0) Java'da "boşluk" sayılmaz; strip() silebilsin diye çevrilir.
        String cleaned = INVISIBLE.matcher(text).replaceAll("").replace(' ', ' ').strip();
        return cleaned.isEmpty() ? null : cleaned;
    }

}
