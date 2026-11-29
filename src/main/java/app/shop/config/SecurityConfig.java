package app.shop.config;

import java.io.IOException;
import java.time.Instant;

import app.shop.auth.AppUserPrincipal;
import app.shop.auth.AuthSession;
import app.shop.auth.LimitedAuthenticationProvider;
import app.shop.auth.LoginAttempts;
import app.shop.auth.LoginLockedException;
import app.shop.auth.Role;
import app.shop.user.AppUserRepository;
import app.shop.web.Htmx;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.access.AccessDeniedHandlerImpl;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.authentication.SavedRequestAwareAuthenticationSuccessHandler;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;

@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity
class SecurityConfig {

    private static final Logger LOG = LoggerFactory.getLogger(SecurityConfig.class);

    private static final String LOGIN_PAGE = "/giris";
    private static final String PHONE_PARAMETER = "phone";

    /** Oturum bitince ya da form anahtarı (CSRF) geçersizken gelen kayıt isteğinin gönderildiği adres. */
    private static final String EXPIRED_URL = "/giris?sure";

    /** Kilitli girişte dönülen adres. */
    private static final String LOCKED_URL = "/giris?kilit";

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, AppUserRepository users, LoginAttempts attempts,
            UserDetailsService userDetailsService, PasswordEncoder passwordEncoder)
            throws Exception {
        // Girişten sonra dönülecek sayfa. Yalnızca gerçek sayfa istekleri saklanır: htmx
        // parçası ya da form gönderimi saklanırsa kullanıcı girişten sonra yarım bir
        // sayfaya düşer. Adres çubuğunda "?continue" de kalmasın.
        HttpSessionRequestCache requestCache = new HttpSessionRequestCache();
        requestCache.setMatchingRequestParameterName(null);
        requestCache.setRequestMatcher(request -> HttpMethod.GET.matches(request.getMethod())
                && !Htmx.isHtmxRequest(request));
        LoginUrlAuthenticationEntryPoint loginPage = new LoginUrlAuthenticationEntryPoint(LOGIN_PAGE);

        // Başarılı girişte son giriş zamanı yazılır (platform yönetimindeki "son giriş"),
        // sonra kullanıcı kaldığı sayfaya döner.
        SavedRequestAwareAuthenticationSuccessHandler afterLogin = new SavedRequestAwareAuthenticationSuccessHandler() {
            @Override
            public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                    Authentication authentication) throws ServletException, IOException {
                Instant now = Instant.now();
                request.getSession().setAttribute(AuthSession.LOGIN_AT, now);
                if (authentication.getPrincipal() instanceof AppUserPrincipal user) {
                    try {
                        users.recordLogin(user.id(), now);
                    } catch (RuntimeException ex) {
                        // Giriş olmuştur; son giriş zamanı yazılamadı diye kullanıcı hata görmesin.
                        LOG.warn("Son giriş zamanı yazılamadı (kullanıcı {})", user.id(), ex);
                    }
                }
                super.onAuthenticationSuccess(request, response, authentication);
            }
        };
        afterLogin.setRequestCache(requestCache);

        // Hatalı giriş: hangi alanın yanlış olduğu söylenmez, her hata aynı adrese döner. Telefon
        // ya da IP kilitliyse (ya da bu deneme kilitlediyse) kilit iletisi gösterilir.
        AuthenticationFailureHandler loginFailed = (request, response, exception) ->
                response.sendRedirect(request.getContextPath()
                        + (exception instanceof LoginLockedException ? LOCKED_URL : "/giris?hata"));

        // Giriş denemesi sınırı kimlik doğrulamanın içindedir: adres nasıl yazılırsa yazılsın
        // (ör. kodlanmış harfle) atlanamaz; deneme, parola denetlenmeden önce sayılır.
        DaoAuthenticationProvider passwords = new DaoAuthenticationProvider(userDetailsService);
        passwords.setPasswordEncoder(passwordEncoder);
        AuthenticationManager authenticationManager = new ProviderManager(
                new LimitedAuthenticationProvider(passwords, attempts));

        // Erişim reddi. Süresi dolmuş ya da bozuk form anahtarı (CSRF) bir yetki sorunu değil:
        // kullanıcı genellikle oturumu bitmiş eski bir sayfadan gönderiyordur. htmx isteğinde
        // sayfa yenilenir; normal istekte giriş sayfası açıklayan iletiyle açılır. Rol yetkisi
        // olmayan istekler bugünkü gibi 403 hata sayfası alır.
        AccessDeniedHandler roleDenied = new AccessDeniedHandlerImpl();
        AccessDeniedHandler accessDenied = (request, response, exception) -> {
            if (!(exception instanceof CsrfException)) {
                roleDenied.handle(request, response, exception);
            } else if (Htmx.isHtmxRequest(request)) {
                response.setHeader("HX-Redirect", Htmx.currentPage(request, LOGIN_PAGE));
                response.setStatus(HttpStatus.FORBIDDEN.value());
            } else {
                response.sendRedirect(request.getContextPath() + EXPIRED_URL);
            }
        };

        http
                .authenticationManager(authenticationManager)
                .requestCache(cache -> cache.requestCache(requestCache))
                // Oturum yokken: sayfa isteği giriş sayfasına yönlenir. htmx isteğinde ise
                // giriş sayfası sayfanın bir parçasına gömülmesin diye tarayıcı, isteğin
                // atıldığı sayfaya yeniden gönderilir; o sayfa girişe yönlendirir ve girişten
                // sonra kullanıcı kaldığı yere döner.
                .exceptionHandling(handling -> handling
                        .authenticationEntryPoint((request, response, exception) -> {
                            if (Htmx.isHtmxRequest(request)) {
                                response.setHeader("HX-Redirect", Htmx.currentPage(request, LOGIN_PAGE));
                                response.setStatus(HttpStatus.UNAUTHORIZED.value());
                            } else {
                                loginPage.commence(request, response, exception);
                            }
                        })
                        .accessDeniedHandler(accessDenied))
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(LOGIN_PAGE, "/css/**", "/js/**", "/favicon.ico", "/error", "/actuator/health")
                        .permitAll()
                        // Ana adres herkese açık değil ama role göre yönlendirir (bkz. HomeController).
                        .requestMatchers("/").authenticated()
                        .requestMatchers("/yonetim/**").hasRole(Role.PLATFORM_ADMIN.name())
                        // Kendi parolasını her kullanıcı değiştirir (platform yöneticisi dahil).
                        .requestMatchers("/parola").authenticated()
                        // Dükkân ekranları: platform yöneticisi dükkânların iş verisini görmez.
                        .anyRequest().hasAnyRole(Role.OWNER.name(), Role.STAFF.name()))
                .formLogin(login -> login
                        .loginPage(LOGIN_PAGE)
                        .usernameParameter(PHONE_PARAMETER)
                        .passwordParameter("password")
                        .successHandler(afterLogin)
                        .failureHandler(loginFailed))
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
