package app.shop.support;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;

import app.shop.support.Fixtures.Shop;

import org.springframework.mock.web.MockHttpSession;
import org.springframework.stereotype.Component;
import org.springframework.test.web.servlet.MockMvc;

/** Testlerde giriş yapıp oturumu döndürür; sonraki isteklerde {@code .session(...)} ile kullanılır. */
@Component
public class Logins {

    private final MockMvc mvc;

    Logins(MockMvc mvc) {
        this.mvc = mvc;
    }

    public MockHttpSession asOwner(Shop shop) throws Exception {
        return logIn(shop.ownerPhone(), Fixtures.PASSWORD);
    }

    public MockHttpSession asStaff(Shop shop) throws Exception {
        return logIn(shop.staffPhone(), Fixtures.PASSWORD);
    }

    public MockHttpSession logIn(String phone, String password) throws Exception {
        return (MockHttpSession) mvc
                .perform(formLogin("/giris").userParameter("phone").user(phone).password(password))
                .andExpect(authenticated())
                .andReturn().getRequest().getSession(false);
    }

}
