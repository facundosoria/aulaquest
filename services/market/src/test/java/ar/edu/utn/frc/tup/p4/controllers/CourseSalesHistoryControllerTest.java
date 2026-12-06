package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto.PageMetadataDto;
import ar.edu.utn.frc.tup.p4.dtos.sales.CourseSalesHistoryDto;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderKind;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.services.impl.CourseSalesHistoryService;
import ar.edu.utn.frc.tup.p4.services.impl.CourseSalesHistoryService.SalesHistoryFilter;
import ar.edu.utn.frc.tup.p4.support.OrganizationMvc;
import ar.edu.utn.frc.tup.p4.support.RestWire;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Web-layer tests for {@link CourseSalesHistoryController}. */
@ExtendWith(MockitoExtension.class)
class CourseSalesHistoryControllerTest {

    private static final String URL = "/api/market/courses/COURSE_A/sales/history";
    private static final UUID REF = UUID.fromString("9d1c6b1e-2f7a-4c55-8a8e-3c2f1b0d9e77");

    @Mock
    private CourseSalesHistoryService historyService;

    @InjectMocks
    private CourseSalesHistoryController controller;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setCustomArgumentResolvers(OrganizationMvc.resolver())
                .defaultRequest(OrganizationMvc.callerRequest())
                .setControllerAdvice(new GlobalExceptionHandler())
                .addPlaceholderValue("app.api.private-path", "/api/market")
                .setMessageConverters(RestWire.converter())
                .build();
    }

    @Test
    @DisplayName("GET /courses/{id}/sales/history - 200 with snake_case rows, page, totals and facets")
    void shouldReturnTheHistory() throws Exception {
        SalesHistoryFilter filter = new SalesHistoryFilter("u-123", 5L, null, LocalDate.of(2026, 10, 1),
                LocalDate.of(2026, 10, 31), "coins_spent,asc", 1, 10, null);
        BigDecimal fifty = new BigDecimal("50.00");
        when(historyService.history(eq(TestOrganizations.ORG_A), eq("COURSE_A"), eq(filter), eq("201"),
                eq(Set.of(UserRole.PROFESSOR))))
                .thenReturn(new CourseSalesHistoryDto(
                        List.of(new CourseSalesHistoryDto.Order(123L, REF, "u-123", "Ana Pérez", OrderKind.DIRECT, 5L,
                                null, "Escudo", ItemType.SHIELD, 1, fifty, Instant.parse("2026-10-30T14:05:12Z"))),
                        new PageMetadataDto(10, 1, 11, 2),
                        new CourseSalesHistoryDto.Totals(11, 11, new BigDecimal("550.00")),
                        new CourseSalesHistoryDto.Facets(
                                List.of(new CourseSalesHistoryDto.StudentFacet("u-123", "Ana Pérez", 11, 11,
                                        new BigDecimal("550.00"))),
                                List.of(new CourseSalesHistoryDto.ItemFacet(OrderKind.CHEST, null, 7L, "Cofre", 1,
                                        1, fifty)))));

        mockMvc.perform(get(URL)
                        .param("student_id", "u-123").param("offer_id", "5").param("chest_id", "")
                        .param("from", "2026-10-01").param("to", "2026-10-31")
                        .param("sort", "coins_spent,asc").param("page", "1").param("size", "10")
                        .header("X-User-Id", "201")
                        .principal(new UsernamePasswordAuthenticationToken("201", null,
                                AuthorityUtils.createAuthorityList("ROLE_PROFESSOR"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].order_id").value(123))
                .andExpect(jsonPath("$.content[0].order_ref").value(REF.toString()))
                .andExpect(jsonPath("$.content[0].student_id").value("u-123"))
                .andExpect(jsonPath("$.content[0].display_name").value("Ana Pérez"))
                .andExpect(jsonPath("$.content[0].order_kind").value("DIRECT"))
                .andExpect(jsonPath("$.content[0].offer_id").value(5))
                .andExpect(jsonPath("$.content[0].chest_id").isEmpty())
                .andExpect(jsonPath("$.content[0].item_name").value("Escudo"))
                .andExpect(jsonPath("$.content[0].item_type").value("SHIELD"))
                .andExpect(jsonPath("$.content[0].units").value(1))
                .andExpect(jsonPath("$.content[0].coins_spent").value(50.00))
                .andExpect(jsonPath("$.content[0].purchased_at").value("2026-10-30T14:05:12Z"))
                .andExpect(jsonPath("$.page.total_elements").value(11))
                .andExpect(jsonPath("$.page.total_pages").value(2))
                .andExpect(jsonPath("$.totals.orders").value(11))
                .andExpect(jsonPath("$.totals.coins_spent").value(550.00))
                .andExpect(jsonPath("$.facets.students[0].display_name").value("Ana Pérez"))
                .andExpect(jsonPath("$.facets.items[0].order_kind").value("CHEST"))
                .andExpect(jsonPath("$.facets.items[0].chest_id").value(7))
                .andExpect(jsonPath("$.facets.items[0].offer_id").isEmpty());
    }

    @Test
    @DisplayName("GET /courses/{id}/sales/history - 400 missing-header without X-User-Id")
    void shouldRequireTheUserId() throws Exception {
        mockMvc.perform(get(URL).principal(new UsernamePasswordAuthenticationToken("201", null,
                        AuthorityUtils.createAuthorityList("ROLE_PROFESSOR"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/missing-header"));
        verifyNoInteractions(historyService);
    }

    @Test
    @DisplayName("GET /courses/{id}/sales/history - a repeated order_ref reaches the filter (#437)")
    void shouldPassEveryRepeatedOrderRef() throws Exception {
        UUID other = UUID.fromString("598b00cf-d186-422b-b1c6-3cee1e1a41c2");
        stubEmptyHistory(List.of(REF, other));

        mockMvc.perform(historyRequest().param("order_ref", REF.toString(), other.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty());
    }

    @Test
    @DisplayName("GET /courses/{id}/sales/history - a comma-separated order_ref reaches the filter (#437)")
    void shouldSplitACommaSeparatedOrderRef() throws Exception {
        UUID other = UUID.fromString("598b00cf-d186-422b-b1c6-3cee1e1a41c2");
        stubEmptyHistory(List.of(REF, other));

        mockMvc.perform(historyRequest().param("order_ref", REF + "," + other))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty());
    }

    private void stubEmptyHistory(List<UUID> orderRefs) {
        SalesHistoryFilter filter = new SalesHistoryFilter(null, null, null, null, null, null, 0, 100, orderRefs);
        when(historyService.history(eq(TestOrganizations.ORG_A), eq("COURSE_A"), eq(filter), eq("201"),
                eq(Set.of(UserRole.PROFESSOR))))
                .thenReturn(new CourseSalesHistoryDto(List.of(), new PageMetadataDto(100, 0, 0, 0),
                        new CourseSalesHistoryDto.Totals(0, 0, BigDecimal.ZERO),
                        new CourseSalesHistoryDto.Facets(List.of(), List.of())));
    }

    private static MockHttpServletRequestBuilder historyRequest() {
        return get(URL)
                .param("size", "100")
                .header("X-User-Id", "201")
                .principal(new UsernamePasswordAuthenticationToken("201", null,
                        AuthorityUtils.createAuthorityList("ROLE_PROFESSOR")));
    }

    @Test
    @DisplayName("GET /courses/{id}/sales/history - 400 when an order_ref is not a UUID (#437)")
    void shouldRejectAMalformedOrderRef() throws Exception {
        mockMvc.perform(get(URL)
                        .param("order_ref", REF.toString(), "42")
                        .header("X-User-Id", "201")
                        .principal(new UsernamePasswordAuthenticationToken("201", null,
                                AuthorityUtils.createAuthorityList("ROLE_PROFESSOR"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("order_ref"));
        verifyNoInteractions(historyService);
    }
}
