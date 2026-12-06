package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import ar.edu.utn.frc.tup.p4.services.ContentEditability.AttemptCounts;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Edicion del cuestionario: la regla "tiene intentos" mira borradores y entregas de todas las
 * composiciones del desafio.
 */
@ExtendWith(MockitoExtension.class)
class JpaContentEditabilityTest {

    @Mock
    private DraftAttemptRepository drafts;
    @Mock
    private EvaluationRepository evaluations;
    @Mock
    private ContentRepository contents;

    private JpaContentEditability editability;
    private UUID challenge;
    private List<UUID> contentIds;

    @BeforeEach
    void setUp() {
        editability = new JpaContentEditability(drafts, evaluations, contents);
        challenge = UUID.randomUUID();
        contentIds = List.of(UUID.randomUUID(), UUID.randomUUID());
    }

    @Test
    @DisplayName("Edicion: un desafio sin contenido no tiene intentos y no consulta borradores ni entregas")
    void challengeWithoutContentHasNoAttempts() {
        when(contents.findActiveIdsByChallengeId(challenge)).thenReturn(List.of());

        assertThat(editability.hasAttempts(challenge)).isFalse();
        verifyNoInteractions(drafts, evaluations);
    }

    @Test
    @DisplayName("Edicion: sin borradores ni entregas el cuestionario se puede editar")
    void noDraftsNorEvaluationsMeansNoAttempts() {
        when(contents.findActiveIdsByChallengeId(challenge)).thenReturn(contentIds);
        when(drafts.existsByContentIdInAndDeletedAtIsNull(contentIds)).thenReturn(false);
        when(evaluations.existsByContentIdInAndDeletedAtIsNull(contentIds)).thenReturn(false);

        assertThat(editability.hasAttempts(challenge)).isFalse();
    }

    @Test
    @DisplayName("D23 (D-B): hasAttemptsIn sin contenidos no consulta y con una entrega responde que tiene intentos")
    void hasAttemptsInChecksDraftsAndSubmissionsOfTheGivenContents() {
        assertThat(editability.hasAttemptsIn(List.of())).isFalse();
        verifyNoInteractions(drafts, evaluations);

        when(drafts.existsByContentIdInAndDeletedAtIsNull(contentIds)).thenReturn(false);
        when(evaluations.existsByContentIdInAndDeletedAtIsNull(contentIds)).thenReturn(true);

        assertThat(editability.hasAttemptsIn(contentIds)).isTrue();
    }

    @Test
    @DisplayName("Edicion: un borrador abierto cuenta como intento")
    void anOpenDraftIsAnAttempt() {
        when(contents.findActiveIdsByChallengeId(challenge)).thenReturn(contentIds);
        when(drafts.existsByContentIdInAndDeletedAtIsNull(contentIds)).thenReturn(true);

        assertThat(editability.hasAttempts(challenge)).isTrue();
        verifyNoInteractions(evaluations);
    }

    @Test
    @DisplayName("Edicion: una entrega sin borrador vigente tambien cuenta como intento")
    void anEvaluationIsAnAttempt() {
        when(contents.findActiveIdsByChallengeId(challenge)).thenReturn(contentIds);
        when(drafts.existsByContentIdInAndDeletedAtIsNull(contentIds)).thenReturn(false);
        when(evaluations.existsByContentIdInAndDeletedAtIsNull(contentIds)).thenReturn(true);

        assertThat(editability.hasAttempts(challenge)).isTrue();
    }

    /**
     * Casos borde de si los contenidos teoricos de un desafio ya tienen intentos (bloquea la edicion)
     * y de cuantos intentos abiertos y entregados tienen.
     */
    @Nested
    @DisplayName("casos borde")
    class EdgeCases {

        private static final UUID CHALLENGE = UUID.fromString("cccccccc-0000-0000-0000-000000000000");
        private static final UUID ORG = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000000");
        private static final List<UUID> IDS = List.of(new UUID(0L, 1L), new UUID(0L, 2L));

        private DraftAttemptRepository drafts;
        private EvaluationRepository evaluations;
        private ContentRepository contents;
        private JpaContentEditability editability;

        @BeforeEach
        void setUp() {
            drafts = mock(DraftAttemptRepository.class);
            evaluations = mock(EvaluationRepository.class);
            contents = mock(ContentRepository.class);
            editability = new JpaContentEditability(drafts, evaluations, contents);
        }

        @Nested
        @DisplayName("hasAttempts(challenge)")
        class HasAttempts {

            @Test
            @DisplayName("sin contenidos activos: false sin consultar intentos")
            void noContents() {
                when(contents.findActiveIdsByChallengeId(CHALLENGE)).thenReturn(List.of());
                assertThat(editability.hasAttempts(CHALLENGE)).isFalse();
                verifyNoInteractions(drafts, evaluations);
            }

            @ParameterizedTest(name = "drafts={0} evaluations={1} -> {2}")
            @CsvSource({"false, false, false", "true, false, true", "false, true, true", "true, true, true"})
            void truthTable(final boolean draft, final boolean evaluation, final boolean expected) {
                when(contents.findActiveIdsByChallengeId(CHALLENGE)).thenReturn(IDS);
                when(drafts.existsByContentIdInAndDeletedAtIsNull(IDS)).thenReturn(draft);
                if (!draft) {
                    when(evaluations.existsByContentIdInAndDeletedAtIsNull(IDS)).thenReturn(evaluation);
                }
                assertThat(editability.hasAttempts(CHALLENGE)).isEqualTo(expected);
            }

            @Test
            @DisplayName("un borrador evita la consulta de evaluaciones")
            void shortCircuit() {
                when(contents.findActiveIdsByChallengeId(CHALLENGE)).thenReturn(IDS);
                when(drafts.existsByContentIdInAndDeletedAtIsNull(IDS)).thenReturn(true);
                assertThat(editability.hasAttempts(CHALLENGE)).isTrue();
                verify(evaluations, never()).existsByContentIdInAndDeletedAtIsNull(any());
            }

            @Test
            @DisplayName("pasa todos los ids de contenidos activos a las dos consultas")
            void passesAllIds() {
                when(contents.findActiveIdsByChallengeId(CHALLENGE)).thenReturn(IDS);
                editability.hasAttempts(CHALLENGE);
                verify(drafts).existsByContentIdInAndDeletedAtIsNull(IDS);
                verify(evaluations).existsByContentIdInAndDeletedAtIsNull(IDS);
            }

            @Test
            @DisplayName("la busqueda sin organizacion nunca usa la consulta por organizacion")
            void unscoped() {
                when(contents.findActiveIdsByChallengeId(CHALLENGE)).thenReturn(List.of());
                editability.hasAttempts(CHALLENGE);
                verify(contents, never()).findActiveIdsByChallengeIdAndOrganizationId(any(), any());
            }
        }

        @Nested
        @DisplayName("hasAttempts(organization, challenge)")
        class HasAttemptsScoped {

            @Test
            @DisplayName("sin contenidos activos en la organizacion: false sin consultar intentos")
            void noContents() {
                when(contents.findActiveIdsByChallengeIdAndOrganizationId(CHALLENGE, ORG)).thenReturn(List.of());
                assertThat(editability.hasAttempts(ORG, CHALLENGE)).isFalse();
                verifyNoInteractions(drafts, evaluations);
            }

            @ParameterizedTest(name = "drafts={0} evaluations={1} -> {2}")
            @CsvSource({"false, false, false", "true, false, true", "false, true, true", "true, true, true"})
            void truthTable(final boolean draft, final boolean evaluation, final boolean expected) {
                when(contents.findActiveIdsByChallengeIdAndOrganizationId(CHALLENGE, ORG)).thenReturn(IDS);
                when(drafts.existsByContentIdInAndDeletedAtIsNull(IDS)).thenReturn(draft);
                if (!draft) {
                    when(evaluations.existsByContentIdInAndDeletedAtIsNull(IDS)).thenReturn(evaluation);
                }
                assertThat(editability.hasAttempts(ORG, CHALLENGE)).isEqualTo(expected);
            }

            @Test
            @DisplayName("pasa desafio y organizacion en el orden del repositorio")
            void argumentOrder() {
                when(contents.findActiveIdsByChallengeIdAndOrganizationId(CHALLENGE, ORG)).thenReturn(List.of());
                editability.hasAttempts(ORG, CHALLENGE);
                verify(contents).findActiveIdsByChallengeIdAndOrganizationId(CHALLENGE, ORG);
                verify(contents, never()).findActiveIdsByChallengeId(any());
            }

            @Test
            @DisplayName("no se ven contenidos de otra organizacion")
            void otherOrganization() {
                final UUID other = UUID.randomUUID();
                when(contents.findActiveIdsByChallengeIdAndOrganizationId(CHALLENGE, ORG)).thenReturn(IDS);
                when(contents.findActiveIdsByChallengeIdAndOrganizationId(CHALLENGE, other)).thenReturn(List.of());
                when(drafts.existsByContentIdInAndDeletedAtIsNull(IDS)).thenReturn(true);
                assertThat(editability.hasAttempts(ORG, CHALLENGE)).isTrue();
                assertThat(editability.hasAttempts(other, CHALLENGE)).isFalse();
            }
        }

        @Nested
        @DisplayName("attempts(challenge)")
        class Counts {

            @Test
            @DisplayName("sin contenidos activos: conteos en cero sin consultar intentos")
            void noContents() {
                when(contents.findActiveIdsByChallengeId(CHALLENGE)).thenReturn(List.of());
                assertThat(editability.attempts(CHALLENGE)).isEqualTo(new AttemptCounts(0, 0));
                verifyNoInteractions(drafts, evaluations);
            }

            @ParameterizedTest(name = "open={0} submitted={1}")
            @CsvSource({"0, 0", "1, 0", "0, 1", "3, 7", "2147483648, 9223372036854775807"})
            void counts(final long open, final long submitted) {
                when(contents.findActiveIdsByChallengeId(CHALLENGE)).thenReturn(IDS);
                when(drafts.countByContentIdInAndClosedFalseAndDeletedAtIsNull(IDS)).thenReturn(open);
                when(evaluations.countByContentIdInAndDeletedAtIsNull(IDS)).thenReturn(submitted);
                final AttemptCounts counts = editability.attempts(CHALLENGE);
                assertThat(counts.open()).isEqualTo(open);
                assertThat(counts.submitted()).isEqualTo(submitted);
            }

            @Test
            @DisplayName("cuenta solo borradores abiertos, nunca usa la consulta de existencia")
            void usesCountQueries() {
                when(contents.findActiveIdsByChallengeId(CHALLENGE)).thenReturn(IDS);
                editability.attempts(CHALLENGE);
                verify(drafts).countByContentIdInAndClosedFalseAndDeletedAtIsNull(IDS);
                verify(drafts, never()).existsByContentIdInAndDeletedAtIsNull(any());
                verify(evaluations, never()).existsByContentIdInAndDeletedAtIsNull(any());
            }
        }

        @Nested
        @DisplayName("attempts(organization, challenge)")
        class CountsScoped {

            @Test
            @DisplayName("sin contenidos activos en la organizacion: conteos en cero")
            void noContents() {
                when(contents.findActiveIdsByChallengeIdAndOrganizationId(CHALLENGE, ORG)).thenReturn(List.of());
                assertThat(editability.attempts(ORG, CHALLENGE)).isEqualTo(new AttemptCounts(0, 0));
                verifyNoInteractions(drafts, evaluations);
            }

            @Test
            @DisplayName("devuelve los dos conteos de los contenidos de la organizacion")
            void counts() {
                when(contents.findActiveIdsByChallengeIdAndOrganizationId(CHALLENGE, ORG)).thenReturn(IDS);
                when(drafts.countByContentIdInAndClosedFalseAndDeletedAtIsNull(IDS)).thenReturn(4L);
                when(evaluations.countByContentIdInAndDeletedAtIsNull(IDS)).thenReturn(9L);
                assertThat(editability.attempts(ORG, CHALLENGE)).isEqualTo(new AttemptCounts(4, 9));
            }

            @Test
            @DisplayName("borradores abiertos sin entregas igual cuentan como intentos")
            void onlyOpen() {
                when(contents.findActiveIdsByChallengeIdAndOrganizationId(CHALLENGE, ORG)).thenReturn(IDS);
                when(drafts.countByContentIdInAndClosedFalseAndDeletedAtIsNull(IDS)).thenReturn(1L);
                assertThat(editability.attempts(ORG, CHALLENGE)).isEqualTo(new AttemptCounts(1, 0));
            }
        }

        @Test
        @DisplayName("AttemptCounts es un valor: campos iguales son iguales")
        void countsValue() {
            assertThat(new AttemptCounts(1, 2)).isEqualTo(new AttemptCounts(1, 2))
                    .hasSameHashCodeAs(new AttemptCounts(1, 2))
                    .isNotEqualTo(new AttemptCounts(2, 1));
        }
    }
}
