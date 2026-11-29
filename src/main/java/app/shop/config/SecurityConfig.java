package app.shop.config;

import app.shop.auth.Role;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;

@Configuration(proxyBeanMethods = false)
class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        // Girişten sonra adres çubuğunda "?continue" kalmasın.
        HttpSessionRequestCache requestCache = new HttpSessionRequestCache();
        requestCache.setMatchingRequestParameterName(null);

        http
                .requestCache(cache -> cache.requestCache(requestCache))
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers("/giris", "/css/**", "/js/**", "/error", "/actuator/health").permitAll()
                        // Ana adres herkese açık değil ama role göre yönlendirir (bkz. HomeController).
                        .requestMatchers("/").authenticated()
                        .requestMatchers("/yonetim/**").hasRole(Role.PLATFORM_ADMIN.name())
                        // Dükkân ekranları: platform yöneticisi dükkânların iş verisini görmez.
                        .anyRequest().hasAnyRole(Role.OWNER.name(), Role.STAFF.name()))
                .formLogin(login -> login
                        .loginPage("/giris")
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
