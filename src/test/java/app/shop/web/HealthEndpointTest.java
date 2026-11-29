package app.shop.web;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import app.shop.support.Fixtures;
import app.shop.support.IntegrationTest;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

class HealthEndpointTest extends IntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    Fixtures fixtures;

    @Test
    void health_isPublic_andReportsOnlyTheStatus() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist());
    }

    @Test
    void otherActuatorEndpoints_areNotExposed() throws Exception {
        MockHttpSession session = (MockHttpSession) mvc
                .perform(formLogin("/giris").userParameter("phone").user(fixtures.createShop().ownerPhone())
                        .password(Fixtures.PASSWORD))
                .andReturn().getRequest().getSession(false);

        mvc.perform(get("/actuator/env").session(session)).andExpect(status().isNotFound());
        mvc.perform(get("/actuator").session(session)).andExpect(status().isNotFound());
    }

}
