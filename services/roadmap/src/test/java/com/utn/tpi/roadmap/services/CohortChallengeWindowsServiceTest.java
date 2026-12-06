package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsProperties;
import com.utn.tpi.roadmap.clients.courses.RestrictionsUnavailableException;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogUnavailableException;
import com.utn.tpi.roadmap.clients.motor.MotorChallenge;
import com.utn.tpi.roadmap.dtos.CohortChallengeWindowsDtos.CohortChallengeWindowItem;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.services.CohortChallengeWindowsService.WindowRange;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.utn.tpi.roadmap.support.CohortWindowFixtures.COHORT;
import static com.utn.tpi.roadmap.support.CohortWindowFixtures.allDates;
import static com.utn.tpi.roadmap.support.CohortWindowFixtures.anyGroupOrDate;
import static com.utn.tpi.roadmap.support.CohortWindowFixtures.dated;
import static com.utn.tpi.roadmap.support.CohortWindowFixtures.inCourseSection;
import static com.utn.tpi.roadmap.support.CohortWindowFixtures.inSectionWindow;
import static com.utn.tpi.roadmap.support.CohortWindowFixtures.node;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** #452: ventanas de todos los desafíos de una cohorte, con la regla de la ventana de a uno. */
@ExtendWith(MockitoExtension.class)
class CohortChallengeWindowsServiceTest {

    private static final String OCT_10 = "2026-10-10T00:00:00Z";
    private static final String OCT_15 = "2026-10-15T00:00:00Z";
    private static final String OCT_20 = "2026-10-20T00:00:00Z";
    private static final String OCT_25 = "2026-10-25T00:00:00Z";
    private static final String NOV_01 = "2026-11-01T00:00:00Z";

    @Mock
    private NodeRepository nodes;

    @Mock
    private CourseRestrictionsClient restrictions;

    @Mock
    private CourseRestrictionsProperties restrictionProperties;

    @Mock
    private MotorCatalogClient motor;

    private CohortChallengeWindowsService service;

    private final UUID loops = UUID.randomUUID();

    private final UUID arrays = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new CohortChallengeWindowsService(nodes, restrictions, restrictionProperties, motor);
        lenient().when(restrictionProperties.zone()).thenReturn(ZoneOffset.UTC);
        lenient().when(motor.lookupChallenges(anyList())).thenAnswer(call -> {
            List<UUID> ids = call.getArgument(0);
            return ids.stream().map(id -> new MotorChallenge(id, NodeType.PRACTICAL_CHALLENGE, "Título " + id)).toList();
        });
    }

    private void cohortHas(NodeEntity... cohortNodes) {
        when(nodes.findCalendarChallengeNodesByCohort(COHORT)).thenReturn(List.of(cohortNodes));
    }

    private List<CohortChallengeWindowItem> listAll() {
        return service.list(COHORT, WindowRange.ANY);
    }

    private static OffsetDateTime at(String instant) {
        return OffsetDateTime.ofInstant(Instant.parse(instant), ZoneOffset.UTC);
    }

    @Nested
    @DisplayName("cohorte sin desafíos con fecha")
    class EmptyCohort {

        @Test
        @DisplayName("sin nodos devuelve vacío sin llamar a Courses ni al Motor")
        void noNodes_returnsEmpty_withoutRemoteCalls() {
            cohortHas();

            assertThat(listAll()).isEmpty();
            verifyNoInteractions(restrictions, motor);
        }

        @Test
        @DisplayName("un nodo sin fechas no va al calendario y no se consulta el Motor")
        void undatedNode_isExcluded() {
            cohortHas(node(loops));

            assertThat(listAll()).isEmpty();
            verifyNoInteractions(motor);
        }

        @Test
        @DisplayName("una ventana que abre cuando ya cerró no va al calendario")
        void emptyWindow_isExcluded() {
            cohortHas(inSectionWindow(dated(loops, OCT_20, null), null, OCT_15));

            assertThat(listAll()).isEmpty();
        }

        @Test
        @DisplayName("una ventana que abre justo cuando cierra se considera vacía")
        void windowOpeningAtItsClose_isExcluded() {
            cohortHas(dated(loops, OCT_15, OCT_15));

            assertThat(listAll()).isEmpty();
        }
    }

    @Nested
    @DisplayName("ventana efectiva")
    class EffectiveWindow {

        @Test
        @DisplayName("devuelve la ventana del nodo con su desafío, nodo, cohorte y título")
        void nodeWindow_isReturnedWithItsIdentifiers() {
            NodeEntity node = dated(loops, OCT_10, OCT_20);
            cohortHas(node);

            assertThat(listAll()).containsExactly(new CohortChallengeWindowItem(
                    loops, node.getId(), COHORT, "Título " + loops, at(OCT_10), at(OCT_20)));
        }

        @Test
        @DisplayName("interseca la ventana de la unidad con la del nodo")
        void intersectsSectionAndNode() {
            cohortHas(inSectionWindow(dated(loops, OCT_15, NOV_01), OCT_10, OCT_25));

            CohortChallengeWindowItem item = listAll().getFirst();

            assertThat(item.from()).isEqualTo(at(OCT_15));
            assertThat(item.until()).isEqualTo(at(OCT_25));
        }

        @Test
        @DisplayName("un desafío con sólo cierre entra con from null")
        void onlyClosing_keepsOpenStart() {
            cohortHas(dated(loops, null, OCT_20));

            CohortChallengeWindowItem item = listAll().getFirst();

            assertThat(item.from()).isNull();
            assertThat(item.until()).isEqualTo(at(OCT_20));
        }

        @Test
        @DisplayName("un desafío con sólo apertura entra con until null")
        void onlyOpening_keepsOpenEnd() {
            cohortHas(dated(loops, OCT_10, null));

            CohortChallengeWindowItem item = listAll().getFirst();

            assertThat(item.from()).isEqualTo(at(OCT_10));
            assertThat(item.until()).isNull();
        }

        @Test
        @DisplayName("una unidad sin sección de Courses no consulta Courses")
        void sectionWithoutCourseSection_skipsCourses() {
            cohortHas(dated(loops, OCT_10, OCT_20));

            listAll();

            verifyNoInteractions(restrictions);
        }
    }

    @Nested
    @DisplayName("condiciones DATE de Courses")
    class CoursesConditions {

        private final UUID courseSection = UUID.randomUUID();

        @Test
        @DisplayName("con ALL, la fecha de Courses acota la ventana del roadmap")
        void allDates_narrowTheRoadmapWindow() {
            cohortHas(inCourseSection(dated(loops, OCT_10, NOV_01), courseSection));
            when(restrictions.restrictionsOf(Set.of(courseSection)))
                    .thenReturn(Map.of(courseSection, allDates("2026-10-15T00:00:00", "2026-10-25T00:00:00")));

            CohortChallengeWindowItem item = listAll().getFirst();

            assertThat(item.from()).isEqualTo(at(OCT_15));
            assertThat(item.until()).isEqualTo(at(OCT_25));
        }

        @Test
        @DisplayName("Courses puede darle fecha a un nodo que en el roadmap no tiene")
        void coursesDates_makeAnUndatedNodeVisible() {
            cohortHas(inCourseSection(node(loops), courseSection));
            when(restrictions.restrictionsOf(Set.of(courseSection)))
                    .thenReturn(Map.of(courseSection, allDates(null, "2026-10-20T00:00:00")));

            assertThat(listAll()).singleElement()
                    .extracting(CohortChallengeWindowItem::until).isEqualTo(at(OCT_20));
        }

        @Test
        @DisplayName("con ANY y comisión no hay cierre global: queda la ventana del roadmap")
        void anyWithGroup_hasNoCohortClosing() {
            cohortHas(inCourseSection(dated(loops, OCT_10, NOV_01), courseSection));
            when(restrictions.restrictionsOf(Set.of(courseSection)))
                    .thenReturn(Map.of(courseSection, anyGroupOrDate(UUID.randomUUID(), "2026-10-20T00:00:00")));

            assertThat(listAll().getFirst().until()).isEqualTo(at(NOV_01));
        }

        @Test
        @DisplayName("si Courses no informa la unidad, no limita, igual que la ventana de a uno")
        void unknownSection_doesNotLimit() {
            cohortHas(inCourseSection(dated(loops, OCT_10, OCT_20), courseSection));
            when(restrictions.restrictionsOf(Set.of(courseSection))).thenReturn(Map.of());

            CohortChallengeWindowItem item = listAll().getFirst();

            assertThat(item.from()).isEqualTo(at(OCT_10));
            assertThat(item.until()).isEqualTo(at(OCT_20));
        }

        @Test
        @DisplayName("pide las condiciones de todas las unidades en una sola llamada")
        void restrictions_areRequestedOnceForAllSections() {
            UUID otherSection = UUID.randomUUID();
            cohortHas(inCourseSection(dated(loops, OCT_10, OCT_20), courseSection),
                    inCourseSection(dated(arrays, OCT_10, OCT_25), otherSection),
                    inCourseSection(dated(arrays, OCT_15, OCT_25), courseSection));
            when(restrictions.restrictionsOf(Set.of(courseSection, otherSection))).thenReturn(Map.of());

            assertThat(listAll()).hasSize(3);
            verify(restrictions, times(1)).restrictionsOf(any());
        }

        @Test
        @DisplayName("si Courses no responde, el error sube para que el controller devuelva 503")
        void coursesDown_propagates() {
            cohortHas(inCourseSection(dated(loops, OCT_10, OCT_20), courseSection));
            when(restrictions.restrictionsOf(any()))
                    .thenThrow(new RestrictionsUnavailableException(new IllegalStateException("Courses caído")));

            assertThatThrownBy(CohortChallengeWindowsServiceTest.this::listAll)
                    .isInstanceOf(RestrictionsUnavailableException.class);
            verifyNoInteractions(motor);
        }
    }

    @Nested
    @DisplayName("filtro por rango [from, to)")
    class RangeFilter {

        private final WindowRange october = new WindowRange(Instant.parse("2026-10-01T00:00:00Z"),
                Instant.parse(NOV_01));

        @Test
        @DisplayName("incluye las ventanas que se solapan con el rango, aunque empiecen antes")
        void overlappingWindow_isIncluded() {
            cohortHas(dated(loops, "2026-09-20T00:00:00Z", OCT_10));

            assertThat(service.list(COHORT, october)).hasSize(1);
        }

        @Test
        @DisplayName("excluye una ventana que cierra justo cuando empieza el rango")
        void windowClosingAtRangeStart_isExcluded() {
            cohortHas(dated(loops, "2026-09-20T00:00:00Z", "2026-10-01T00:00:00Z"));

            assertThat(service.list(COHORT, october)).isEmpty();
        }

        @Test
        @DisplayName("excluye una ventana que abre justo cuando termina el rango")
        void windowOpeningAtRangeEnd_isExcluded() {
            cohortHas(dated(loops, NOV_01, "2026-11-10T00:00:00Z"));

            assertThat(service.list(COHORT, october)).isEmpty();
        }

        @Test
        @DisplayName("incluye una ventana sin cierre que abrió antes del rango")
        void openEndedWindow_isIncluded() {
            cohortHas(dated(loops, "2026-09-01T00:00:00Z", null));

            assertThat(service.list(COHORT, october)).hasSize(1);
        }

        @Test
        @DisplayName("si nada cae en el rango no consulta el Motor")
        void nothingInRange_skipsMotor() {
            cohortHas(dated(loops, "2026-12-01T00:00:00Z", "2026-12-10T00:00:00Z"));

            assertThat(service.list(COHORT, october)).isEmpty();
            verifyNoInteractions(motor);
        }

        @Test
        @DisplayName("un rango con un solo extremo limita sólo ese lado")
        void halfOpenRange_limitsOneSide() {
            cohortHas(dated(loops, OCT_10, OCT_15), dated(arrays, OCT_20, OCT_25));

            List<CohortChallengeWindowItem> fromOct18 = service.list(COHORT,
                    new WindowRange(Instant.parse("2026-10-18T00:00:00Z"), null));

            assertThat(fromOct18).extracting(CohortChallengeWindowItem::challengeId).containsExactly(arrays);
        }
    }

    @Nested
    @DisplayName("títulos del Motor")
    class Titles {

        @Test
        @DisplayName("si el Motor no responde las ventanas salen igual, con title null")
        void motorDown_keepsWindowsWithoutTitle() {
            cohortHas(dated(loops, OCT_10, OCT_20), dated(arrays, OCT_10, OCT_25));
            when(motor.lookupChallenges(anyList()))
                    .thenThrow(new MotorCatalogUnavailableException(new IllegalStateException("Motor caído")));

            assertThat(listAll()).hasSize(2).allSatisfy(item -> assertThat(item.title()).isNull());
        }

        @Test
        @DisplayName("con el Motor arriba, un desafío que no está publicado no va al calendario")
        void unpublishedChallenge_isExcluded() {
            cohortHas(dated(loops, OCT_10, OCT_20), dated(arrays, OCT_10, OCT_25));
            when(motor.lookupChallenges(anyList()))
                    .thenReturn(List.of(new MotorChallenge(loops, NodeType.PRACTICAL_CHALLENGE, "Bucles")));

            assertThat(listAll()).extracting(CohortChallengeWindowItem::challengeId).containsExactly(loops);
        }

        @Test
        @DisplayName("un título nulo del Motor se conserva sin descartar el desafío")
        void nullTitleFromMotor_isKept() {
            cohortHas(dated(loops, OCT_10, OCT_20));
            when(motor.lookupChallenges(anyList()))
                    .thenReturn(List.of(new MotorChallenge(loops, NodeType.PRACTICAL_CHALLENGE, null)));

            assertThat(listAll()).singleElement().extracting(CohortChallengeWindowItem::title).isNull();
        }

        @Test
        @DisplayName("pide al Motor cada desafío una sola vez aunque esté en varios nodos")
        void motor_isAskedOncePerChallenge() {
            cohortHas(dated(loops, OCT_10, OCT_20), dated(loops, OCT_15, OCT_25));

            List<CohortChallengeWindowItem> items = listAll();

            assertThat(items).hasSize(2).extracting(CohortChallengeWindowItem::nodeId).doesNotHaveDuplicates();
            verify(motor).lookupChallenges(List.of(loops));
        }
    }

    @Nested
    @DisplayName("orden")
    class Ordering {

        @Test
        @DisplayName("ordena por cierre, con los que no cierran al final")
        void sortsByClosingWithOpenEndedLast() {
            cohortHas(dated(loops, OCT_10, null), dated(arrays, OCT_10, OCT_25), dated(arrays, OCT_10, OCT_15));

            assertThat(listAll()).extracting(CohortChallengeWindowItem::until)
                    .containsExactly(at(OCT_15), at(OCT_25), null);
        }

        @Test
        @DisplayName("a igual cierre, primero el que no tiene apertura y después el que abre antes")
        void tiesOnClosing_sortByOpening() {
            cohortHas(dated(loops, OCT_15, OCT_25), dated(arrays, null, OCT_25), dated(arrays, OCT_10, OCT_25));

            assertThat(listAll()).extracting(CohortChallengeWindowItem::from)
                    .containsExactly(null, at(OCT_10), at(OCT_15));
        }
    }

    @Nested
    @DisplayName("WindowRange")
    class Range {

        @ParameterizedTest(name = "from={0} to={1} → inválido={2}")
        @CsvSource(nullValues = "-", value = {
            "2026-10-31T00:00:00Z, 2026-10-01T00:00:00Z, true",
            "2026-10-01T00:00:00Z, 2026-10-01T00:00:00Z, true",
            "2026-10-01T00:00:00Z, 2026-10-31T00:00:00Z, false",
            "-, 2026-10-01T00:00:00Z, false",
            "2026-10-01T00:00:00Z, -, false",
            "-, -, false"
        })
        @DisplayName("es inválido sólo si from no es anterior a to")
        void invalid_onlyWhenFromIsNotBeforeTo(Instant from, Instant to, boolean invalid) {
            assertThat(new WindowRange(from, to).invalid()).isEqualTo(invalid);
        }
    }
}
