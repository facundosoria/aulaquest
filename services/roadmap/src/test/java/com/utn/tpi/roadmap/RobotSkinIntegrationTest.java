package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.clients.market.MarketRobotSkinsClient;
import com.utn.tpi.roadmap.clients.market.MarketRobotSkinsUnavailableException;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.models.RobotSkin;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Skin del robot de punta a punta contra la base real (H2) y la cadena de seguridad real, con
 * Market simulado: equipar, leer, merge del avatar, campo propiedad del servidor, aislamiento
 * por organización y las dos formas de autenticación (servicio y persona).
 */
@SpringBootTest
class RobotSkinIntegrationTest {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    /** Organización dueña de los datos en los casos de un solo tenant. */
    private static final UUID ORG_A = UUID.fromString("00000000-0000-4000-8000-0000000000a1");

    /** Otra organización, para el aislamiento. */
    private static final UUID ORG_B = UUID.fromString("00000000-0000-4000-8000-0000000000b2");

    private static final String READ_SCOPE = "roadmap.robot-skins.read";

    private static final String WRITE_SCOPE = "roadmap.robot-skins.write";

    private static final String EQUIP_GOLD = "{\"skin_id\":\"ROBOT_SKIN_GOLD\"}";

    @Autowired
    private WebApplicationContext context;

    /** Posesión según Market. */
    @MockitoBean
    private MarketRobotSkinsClient market;

    private MockMvc mvc;

    private UUID student;

    /** Organizaciones con las que Roadmap consultó a Market. */
    private final List<UUID> marketOrganizations = new ArrayList<>();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        student = UUID.randomUUID();
        reset(market);
        marketOrganizations.clear();
        ownsInMarket(Set.of(RobotSkin.RED, RobotSkin.SILVER, RobotSkin.GOLD));
    }

    private void ownsInMarket(Set<RobotSkin> owned) {
        when(market.ownedBy(any(UUID.class))).thenAnswer(invocation -> {
            marketOrganizations.add(OrganizationContext.requireCurrent());
            return owned;
        });
    }

    @Test
    void withoutAvatarTheEquippedSkinIsBlue() throws Exception {
        equippedBy(ORG_A).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.skin_id").value("ROBOT_SKIN_BLUE"))
                .andExpect(jsonPath("$.data.robot_variant").value("A"));
    }

    @Test
    void theBlueOneIsEquippedWithoutAskingMarket() throws Exception {
        equip(ORG_A, "{\"skin_id\":\"ROBOT_SKIN_BLUE\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.robot_variant").value("A"));

        assertThat(marketOrganizations).isEmpty();
    }

    @Test
    void anOwnedSkinIsEquippedAndReadBack() throws Exception {
        equip(ORG_A, EQUIP_GOLD).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.skin_id").value("ROBOT_SKIN_GOLD"))
                .andExpect(jsonPath("$.data.robot_variant").value("gold"));

        equippedBy(ORG_A).andExpect(jsonPath("$.data.skin_id").value("ROBOT_SKIN_GOLD"))
                .andExpect(jsonPath("$.data.robot_variant").value("gold"));
        assertThat(marketOrganizations).containsExactly(ORG_A);
    }

    @Test
    void equippingTheSameSkinTwiceIsIdempotent() throws Exception {
        equip(ORG_A, EQUIP_GOLD).andExpect(status().isOk());
        equip(ORG_A, EQUIP_GOLD).andExpect(status().isOk());

        equippedBy(ORG_A).andExpect(jsonPath("$.data.skin_id").value("ROBOT_SKIN_GOLD"));
    }

    @Test
    void theEquippedSkinDoesNotDependOnThePetBeingARobot() throws Exception {
        saveAvatar(ORG_A, "{\"avatar\":{\"pet\":\"chicken\",\"chicken_variant\":\"B\"}}").andExpect(status().isOk());

        equip(ORG_A, "{\"skin_id\":\"ROBOT_SKIN_RED\"}").andExpect(status().isOk());

        equippedBy(ORG_A).andExpect(jsonPath("$.data.skin_id").value("ROBOT_SKIN_RED"));
        pet(ORG_A).andExpect(jsonPath("$.data.pet").value("CHICKEN"))
                .andExpect(jsonPath("$.data.color").value("B"));
    }

    @Test
    void thePetColorIsTheEquippedVariantAsStored() throws Exception {
        saveAvatar(ORG_A, "{\"avatar\":{\"pet\":\"robot\"}}").andExpect(status().isOk());
        equip(ORG_A, EQUIP_GOLD).andExpect(status().isOk());

        pet(ORG_A).andExpect(jsonPath("$.data.pet").value("ROBOT"))
                .andExpect(jsonPath("$.data.color").value("gold"));

        equip(ORG_A, "{\"skin_id\":\"ROBOT_SKIN_RED\"}").andExpect(status().isOk());
        pet(ORG_A).andExpect(jsonPath("$.data.color").value("B"));
    }

    @Test
    void equippingMergesIntoTheExistingAvatarAndKeepsTheOtherKeys() throws Exception {
        saveAvatar(ORG_A, "{\"avatar\":{\"pet\":\"robot\",\"skin\":\"light\",\"hat\":\"cap\"}}")
                .andExpect(status().isOk());

        equip(ORG_A, EQUIP_GOLD).andExpect(status().isOk());

        avatar(ORG_A).andExpect(jsonPath("$.data.avatar.pet").value("robot"))
                .andExpect(jsonPath("$.data.avatar.skin").value("light"))
                .andExpect(jsonPath("$.data.avatar.hat").value("cap"))
                .andExpect(jsonPath("$.data.avatar.robot_variant").value("gold"));
    }

    @Test
    void equippingWithoutAnAvatarCreatesTheRowWithOnlyTheVariant() throws Exception {
        equip(ORG_A, "{\"skin_id\":\"ROBOT_SKIN_SILVER\"}").andExpect(status().isOk());

        avatar(ORG_A).andExpect(jsonPath("$.data.avatar.robot_variant").value("silver"))
                .andExpect(jsonPath("$.data.avatar.pet").doesNotExist());
    }

    @Test
    void theGenericAvatarSaveCannotChangeTheVariant() throws Exception {
        equip(ORG_A, "{\"skin_id\":\"ROBOT_SKIN_RED\"}").andExpect(status().isOk());

        saveAvatar(ORG_A, "{\"avatar\":{\"pet\":\"robot\",\"robot_variant\":\"gold\",\"skin\":\"dark\"}}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.avatar.robot_variant").value("B"))
                .andExpect(jsonPath("$.data.avatar.skin").value("dark"));

        equippedBy(ORG_A).andExpect(jsonPath("$.data.skin_id").value("ROBOT_SKIN_RED"));
    }

    @Test
    void theGenericAvatarSaveNeverWritesAVariantWhenThereWasNone() throws Exception {
        saveAvatar(ORG_A, "{\"avatar\":{\"pet\":\"robot\",\"robot_variant\":\"gold\"}}").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.avatar.robot_variant").doesNotExist());

        equippedBy(ORG_A).andExpect(jsonPath("$.data.skin_id").value("ROBOT_SKIN_BLUE"));
    }

    @Test
    void aSkinTheStudentDoesNotOwnAnswers403AndKeepsTheEquippedOne() throws Exception {
        ownsInMarket(Set.of(RobotSkin.RED));
        equip(ORG_A, "{\"skin_id\":\"ROBOT_SKIN_RED\"}").andExpect(status().isOk());

        equip(ORG_A, EQUIP_GOLD).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ROBOT_SKIN_NOT_OWNED"));

        equippedBy(ORG_A).andExpect(jsonPath("$.data.skin_id").value("ROBOT_SKIN_RED"));
    }

    @Test
    void marketDownAnswers503AndNothingIsWritten() throws Exception {
        when(market.ownedBy(any(UUID.class)))
                .thenThrow(new MarketRobotSkinsUnavailableException(new IllegalStateException("down")));

        equip(ORG_A, EQUIP_GOLD).andExpect(status().isServiceUnavailable());

        equippedBy(ORG_A).andExpect(jsonPath("$.data.skin_id").value("ROBOT_SKIN_BLUE"));
        avatar(ORG_A).andExpect(jsonPath("$.data.avatar").doesNotExist());
    }

    @Test
    void anUnknownSkinAnswers400() throws Exception {
        equip(ORG_A, "{\"skin_id\":\"ROBOT_SKIN_PLATINUM\"}").andExpect(status().isBadRequest());
        equip(ORG_A, "{\"skin_id\":\"\"}").andExpect(status().isBadRequest());
        equip(ORG_A, "{}").andExpect(status().isBadRequest());
    }

    @Test
    void aSkinEquippedInOneOrganizationIsInvisibleToAnother() throws Exception {
        equip(ORG_A, EQUIP_GOLD).andExpect(status().isOk());

        equippedBy(ORG_B).andExpect(jsonPath("$.data.skin_id").value("ROBOT_SKIN_BLUE"));
        equippedBy(ORG_A).andExpect(jsonPath("$.data.skin_id").value("ROBOT_SKIN_GOLD"));
    }

    @Test
    void marketIsAskedInTheOrganizationOfTheToken() throws Exception {
        equip(ORG_B, EQUIP_GOLD).andExpect(status().isOk());

        assertThat(marketOrganizations).containsExactly(ORG_B);
    }

    @Test
    void aStudentCanEquipTheirOwnSkinThroughTheMeRoute() throws Exception {
        mvc.perform(person(put(API + "/students/me/robot-skin"), ORG_A, student)
                        .contentType(MediaType.APPLICATION_JSON).content(EQUIP_GOLD))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.skin_id").value("ROBOT_SKIN_GOLD"));

        equippedBy(ORG_A).andExpect(jsonPath("$.data.robot_variant").value("gold"));
    }

    @Test
    void theMeRouteDoesNotEquipWithoutOwnership() throws Exception {
        ownsInMarket(Set.of());

        mvc.perform(person(put(API + "/students/me/robot-skin"), ORG_A, student)
                        .contentType(MediaType.APPLICATION_JSON).content(EQUIP_GOLD))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ROBOT_SKIN_NOT_OWNED"));
    }

    @Test
    void aPersonCannotUseTheServiceRoutesEvenForThemselves() throws Exception {
        mvc.perform(person(get(API + "/students/" + student + "/robot-skin"), ORG_A, student))
                .andExpect(status().isForbidden());
        mvc.perform(person(put(API + "/students/" + student + "/robot-skin"), ORG_A, student)
                        .contentType(MediaType.APPLICATION_JSON).content(EQUIP_GOLD))
                .andExpect(status().isForbidden());

        equippedBy(ORG_A).andExpect(jsonPath("$.data.skin_id").value("ROBOT_SKIN_BLUE"));
    }

    @Test
    void aServiceNeedsTheScopeOfTheOperation() throws Exception {
        mvc.perform(service(get(API + "/students/" + student + "/robot-skin"), ORG_A, WRITE_SCOPE))
                .andExpect(status().isForbidden());
        mvc.perform(service(get(API + "/students/" + student + "/robot-skin"), ORG_A, "other.scope"))
                .andExpect(status().isForbidden());
        mvc.perform(service(put(API + "/students/" + student + "/robot-skin"), ORG_A, READ_SCOPE)
                        .contentType(MediaType.APPLICATION_JSON).content(EQUIP_GOLD))
                .andExpect(status().isForbidden());

        equippedBy(ORG_A).andExpect(jsonPath("$.data.skin_id").value("ROBOT_SKIN_BLUE"));
    }

    @Test
    void aServiceCannotUseTheMeRoute() throws Exception {
        mvc.perform(service(put(API + "/students/me/robot-skin"), ORG_A, WRITE_SCOPE)
                        .contentType(MediaType.APPLICATION_JSON).content(EQUIP_GOLD))
                .andExpect(status().isForbidden());
    }

    @Test
    void withoutIdentityTheRoutesAreClosed() throws Exception {
        mvc.perform(get(API + "/students/" + student + "/robot-skin")).andExpect(status().is4xxClientError());
    }

    private ResultActions equippedBy(UUID organization) throws Exception {
        return mvc.perform(service(get(API + "/students/" + student + "/robot-skin"), organization, READ_SCOPE));
    }

    private ResultActions equip(UUID organization, String body) throws Exception {
        return mvc.perform(service(put(API + "/students/" + student + "/robot-skin"), organization, WRITE_SCOPE)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions saveAvatar(UUID organization, String body) throws Exception {
        return mvc.perform(person(put(API + "/students/me/avatar"), organization, student)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions avatar(UUID organization) throws Exception {
        return mvc.perform(person(get(API + "/students/me/avatar"), organization, student));
    }

    private ResultActions pet(UUID organization) throws Exception {
        return mvc.perform(person(get(API + "/students/me/pet"), organization, student));
    }

    private static MockHttpServletRequestBuilder service(MockHttpServletRequestBuilder request,
                                                         UUID organization, String scope) {
        return request.header("X-Principal-Type", "service")
                .header("X-Organization-Id", organization.toString())
                .header("X-Service-Id", "practical-challenge-service")
                .header("X-Service-Scopes", "MS," + scope);
    }

    private static MockHttpServletRequestBuilder person(MockHttpServletRequestBuilder request,
                                                        UUID organization, UUID userId) {
        return request.header("X-Principal-Type", "user")
                .header("X-User-Id", userId.toString())
                .header("X-User-Roles", "STUDENT")
                .header("X-Organization-Id", organization.toString());
    }
}
