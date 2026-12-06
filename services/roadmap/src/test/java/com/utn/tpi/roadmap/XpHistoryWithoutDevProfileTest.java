package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.controllers.XpHistoryController;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Issue #349: fuera del perfil {@code dev}, como en producción, el
 * historial de XP de producto existe y responde 200.
 */
@SpringBootTest
class XpHistoryWithoutDevProfileTest {

    @Autowired
    private WebApplicationContext context;

    @Test
    void endpointExistsWithoutDevProfile() throws Exception {
        assertThat(((ApplicationContext) context).getBeanNamesForType(XpHistoryController.class)).isNotEmpty();

        UUID admin = UUID.randomUUID();
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        mvc.perform(get("/api/roadmap/courses/" + UUID.randomUUID() + "/students/" + UUID.randomUUID() + "/xp-history")
                        .header("X-Principal-Type", "user").header("X-Organization-Id", TestOrganization.ID.toString())
                        .header("X-User-Id", admin.toString())
                        .header("X-User-Roles", Roles.ADMIN))
                .andExpect(status().isOk());
    }
}
