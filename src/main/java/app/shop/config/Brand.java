package app.shop.config;

import org.springframework.stereotype.Component;

/** Ekranda görünen ürün adı. Şablonlarda {@code ${@brand.name}} ile okunur. */
@Component("brand")
public class Brand {

    private final String name;

    Brand(AppProperties properties) {
        this.name = properties.productName();
    }

    public String getName() {
        return name;
    }

}
