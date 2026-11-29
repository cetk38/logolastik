package app.shop.config;

import app.shop.auth.Role;
import app.shop.web.Htmx;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;

@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity
class SecurityConfig {

    private static final String LOGIN_PAGE = "/giris";

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        // Girişten sonra dönülecek sayfa. Yalnızca gerçek sayfa istekleri saklanır: htmx
        // parçası ya da form gönderimi saklanırsa kullanıcı girişten sonra yarım bir
        // sayfaya düşer. Adres çubuğunda "?continue" de kalmasın.
        HttpSessionRequestCache requestCache = new HttpSessionRequestCache();
        requestCache.setMatchingRequestParameterName(null);
        requestCache.setRequestMatcher(request -> HttpMethod.GET.matches(request.getMethod())
                && !Htmx.isHtmxRequest(request));
        LoginUrlAuthenticationEntryPoint loginPage = new LoginUrlAuthenticationEntryPoint(LOGIN_PAGE);

        http
                .requestCache(cache -> cache.requestCache(requestCache))
                // Oturum yokken: sayfa isteği giriş sayfasına yönlenir. htmx isteğinde ise
                // giriş sayfası sayfanın bir parçasına gömülmesin diye tarayıcı, isteğin
                // atıldığı sayfaya yeniden gönderilir; o sayfa girişe yönlendirir ve girişten
                // sonra kullanıcı kaldığı yere döner.
                .exceptionHandling(handling -> handling.authenticationEntryPoint((request, response, exception) -> {
                    if (Htmx.isHtmxRequest(request)) {
                        response.setHeader("HX-Redirect", Htmx.currentPage(request, LOGIN_PAGE));
                        response.setStatus(HttpStatus.UNAUTHORIZED.value());
                    } else {
                        loginPage.commence(request, response, exception);
                    }
                }))
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(LOGIN_PAGE, "/css/**", "/js/**", "/favicon.ico", "/error", "/actuator/health")
                        .permitAll()
                        // Ana adres herkese açık değil ama role göre yönlendirir (bkz. HomeController).
                        .requestMatchers("/").authenticated()
                        .requestMatchers("/yonetim/**").hasRole(Role.PLATFORM_ADMIN.name())
                        // Dükkân ekranları: platform yöneticisi dükkânların iş verisini görmez.
                        .anyRequest().hasAnyRole(Role.OWNER.name(), Role.STAFF.name()))
                .formLogin(login -> login
                        .loginPage(LOGIN_PAGE)
                        .usernameParameter("phone")
                        .passwordParameter("password")
                        // Hangi alanın yanlış olduğu söylenmez: her hata aynı adrese döner.
                        .failureUrl("/giris?hata"))
                .logout(logout -> logout
                        .logoutUrl("/cikis")
                        .logoutSuccessUrl("/giris?cikis"));
        return http.build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

}
