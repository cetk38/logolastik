package app.shop.web;

import app.shop.tenant.TenantService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** {@link ShopAccessInterceptor}'ı bütün adreslere bağlar ve salt okunur reddini gösterir. */
@Configuration(proxyBeanMethods = false)
class ShopAccessConfig implements WebMvcConfigurer {

    private final ShopAccessInterceptor interceptor;

    ShopAccessConfig(ShopAccessInterceptor interceptor) {
        this.interceptor = interceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(interceptor).excludePathPatterns("/css/**", "/js/**", "/favicon.ico", "/error");
    }

    /** Salt okunur dükkânda kayıt isteği: 403 ve açıklayan sayfa. */
    @ControllerAdvice(basePackages = "app.shop")
    static class ReadOnlyAdvice {

        private final TenantService tenants;

        ReadOnlyAdvice(TenantService tenants) {
            this.tenants = tenants;
        }

        @ExceptionHandler(ShopReadOnlyException.class)
        String readOnly(HttpServletRequest request, HttpServletResponse response, Model model) {
            response.setStatus(HttpStatus.FORBIDDEN.value());
            if (Htmx.isHtmxRequest(request)) {
                // Parça yerine sayfa yenilensin: üstteki şerit durumu açıklar.
                response.setHeader("HX-Redirect", Htmx.currentPage(request, "/"));
                return null;
            }
            model.addAttribute("shop", tenants.findCurrentShop().orElse(null));
            return "salt-okunur";
        }

    }

}
