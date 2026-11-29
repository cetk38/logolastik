package app.shop.auth;

import app.shop.common.PhoneNumbers;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

/**
 * Giriş için kullanıcıyı telefonla bulur.
 *
 * <p>Giriş anında kiracı bilinmediği için kullanıcı RLS altında aranamaz. Arama,
 * yalnızca telefonu tam eşleşen etkin kullanıcıyı döndüren {@code auth_find_user}
 * veritabanı işleviyle yapılır (bkz. V2 göçü). Pasif kullanıcı "bulunamadı" sayılır;
 * böylece giriş ekranı hesabın var olup olmadığını belli etmez.
 */
@Service
class PhoneUserDetailsService implements UserDetailsService {

    private final JdbcClient jdbc;

    PhoneUserDetailsService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public UserDetails loadUserByUsername(String username) {
        String phone = PhoneNumbers.normalizeMobile(username)
                .orElseThrow(() -> new UsernameNotFoundException("Geçersiz telefon"));
        return jdbc.sql("select id, tenant_id, full_name, phone, password_hash, role from auth_find_user(:phone)")
                .param("phone", phone)
                .query((rs, rowNum) -> new AppUserPrincipal(
                        rs.getLong("id"),
                        rs.getObject("tenant_id", Long.class),
                        rs.getString("full_name"),
                        rs.getString("phone"),
                        rs.getString("password_hash"),
                        Role.valueOf(rs.getString("role"))))
                .optional()
                .orElseThrow(() -> new UsernameNotFoundException("Kullanıcı bulunamadı"));
    }

}
