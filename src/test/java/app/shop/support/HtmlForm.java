package app.shop.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.web.util.HtmlUtils;

/**
 * Sayfadaki bir formu tarayıcının göreceği gibi okur: gönderilecek alanlar ve basılabilecek
 * düğmeler. Testte "sayfayı aç, düğmeye bas, dönen sayfayla devam et" akışını kurmaya yarar;
 * böylece şablonun gerçekten ürettiği alan adları ve değerleri sınanır.
 *
 * <p>Tarayıcı gibi davranır: seçili olmayan radyo düğmeleri ve {@code disabled} alanlar
 * gönderilmez, boş metin alanları boş metin olarak gönderilir. CSRF alanı alınmaz; testler
 * onu {@code csrf()} ile ekler.
 */
public final class HtmlForm {

    private static final Pattern INPUT = Pattern.compile("<input\\b([^>]*)>");
    private static final Pattern TEXTAREA = Pattern.compile("<textarea\\b([^>]*)>(.*?)</textarea>", Pattern.DOTALL);
    private static final Pattern BUTTON = Pattern.compile("<button\\b([^>]*)>");
    private static final Pattern ATTRIBUTE = Pattern
            .compile("([a-zA-Z_:][-a-zA-Z0-9_:.]*)(?:\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'))?");

    private final Map<String, String> fields = new LinkedHashMap<>();
    private final List<String> buttons;

    private HtmlForm(String formHtml) {
        Matcher input = INPUT.matcher(formHtml);
        while (input.find()) {
            Map<String, String> attributes = attributes(input.group(1));
            String name = attributes.get("name");
            String type = attributes.getOrDefault("type", "text");
            if (name == null || name.equals("_csrf") || attributes.containsKey("disabled")) {
                continue;
            }
            boolean choice = type.equals("radio") || type.equals("checkbox");
            if (choice && !attributes.containsKey("checked")) {
                continue;
            }
            fields.put(name, attributes.getOrDefault("value", choice ? "on" : ""));
        }
        Matcher textarea = TEXTAREA.matcher(formHtml);
        while (textarea.find()) {
            String name = attributes(textarea.group(1)).get("name");
            if (name != null) {
                fields.put(name, HtmlUtils.htmlUnescape(textarea.group(2)));
            }
        }
        this.buttons = buttons(formHtml);
    }

    /** Sayfadaki (ya da parçadaki) {@code id} özniteliği verilen formu okur. */
    public static HtmlForm of(String html, String formId) {
        Matcher form = Pattern.compile("<form\\b[^>]*\\bid=\"" + Pattern.quote(formId) + "\"[^>]*>(.*?)</form>",
                Pattern.DOTALL).matcher(html);
        assertThat(form.find()).as("sayfada #%s formu olmalı", formId).isTrue();
        return new HtmlForm(form.group(1));
    }

    /** Verilen HTML'deki {@code name="op"} düğmelerinin değerleri (ör. arama sonucu parçası). */
    public static List<String> buttons(String html) {
        List<String> values = new ArrayList<>();
        Matcher button = BUTTON.matcher(html);
        while (button.find()) {
            Map<String, String> attributes = attributes(button.group(1));
            if ("op".equals(attributes.get("name")) && attributes.containsKey("value")) {
                values.add(attributes.get("value"));
            }
        }
        return values;
    }

    /** Alanın gönderilecek değeri; alan yoksa {@code null}. */
    public String get(String name) {
        return fields.get(name);
    }

    public boolean has(String name) {
        return fields.containsKey(name);
    }

    /** Alana yazar (ya da radyo düğmesini seçer). */
    public HtmlForm set(String name, String value) {
        fields.put(name, value);
        return this;
    }

    /** Formdaki {@code name="op"} düğmelerinin değerleri. */
    public List<String> buttons() {
        return buttons;
    }

    /** Formu verilen adrese gönderen istek; oturum ve CSRF çağıranda eklenir. */
    public MockHttpServletRequestBuilder post(String url) {
        MockHttpServletRequestBuilder request = MockMvcRequestBuilders.post(url);
        fields.forEach(request::param);
        return request;
    }

    private static Map<String, String> attributes(String tag) {
        Map<String, String> attributes = new LinkedHashMap<>();
        Matcher attribute = ATTRIBUTE.matcher(tag);
        while (attribute.find()) {
            String value = attribute.group(2) != null ? attribute.group(2) : attribute.group(3);
            attributes.putIfAbsent(attribute.group(1), value == null ? "" : HtmlUtils.htmlUnescape(value));
        }
        return attributes;
    }

}
