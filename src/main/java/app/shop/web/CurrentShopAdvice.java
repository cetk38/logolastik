package app.shop.web;

import app.shop.tenant.CurrentShop;
import app.shop.tenant.TenantService;

import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/** Her sayfaya oturumdaki dükkânı ({@code shop}) ekler; üst şerit dükkân adını buradan alır. */
@ControllerAdvice(basePackages = "app.shop")
class CurrentShopAdvice {

    private final TenantService tenantService;

    CurrentShopAdvice(TenantService tenantService) {
        this.tenantService = tenantService;
    }

    @ModelAttribute("shop")
    CurrentShop shop() {
        return tenantService.findCurrentShop().orElse(null);
    }

}
