package app.shop.web;

import app.shop.tenant.CurrentShop;
import app.shop.tenant.TenantService;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/**
 * Her sayfaya oturumdaki dükkânı ({@code shop}) ve menüde vurgulanacak bölümü ({@code nav})
 * ekler; menü dükkân adını ve bulunulan sayfayı buradan alır.
 */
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

    @ModelAttribute("nav")
    NavSection nav(HttpServletRequest request) {
        return NavSection.of(request.getRequestURI().substring(request.getContextPath().length()));
    }

}
