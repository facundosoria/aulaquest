package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.DistributionMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import ar.edu.utn.frc.tup.p4.entities.ContentDrawRuleEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentItemEntity;
import org.junit.jupiter.api.Nested;
import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * HU89 y HU100: la revision que el motor congela al publicar un desafio. Sumar la opcion de orden
 * aleatorio no puede cambiar la revision de un contenido que no la usa: si cambiara, el motor daria
 * por desactualizados todos los desafios ya publicados y sus copias responderian 409.
 */
class ContentRevisionTest {

    @Test
    @DisplayName("HU100: sin orden aleatorio, la revision es la misma definicion que antes de HU100")
    void withoutShuffleTheRevisionKeepsItsFormerDefinition() throws Exception {
        final String before = "IMMEDIATE|100.00|100|STANDARD|CLASSIC|FREE|WALKWAY";
        final String expected = ContentRevision.PREFIX
                + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                        .digest(before.getBytes(StandardCharsets.UTF_8)));

        assertEquals(expected, ContentRevision.of(content(false)));
    }

    @Test
    @DisplayName("HU100: con orden aleatorio, la revision cambia")
    void withShuffleTheRevisionChanges() {
        assertNotEquals(ContentRevision.of(content(false)), ContentRevision.of(content(true)));
    }

    private static ContentEntity content(final boolean shuffle) {
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), "teacher-hu100",
                Instant.parse("2026-10-19T00:00:00Z"));
        content.setCorrection(CorrectionMode.IMMEDIATE);
        content.setTotalPoints(new BigDecimal("100"));
        content.setShuffleQuestions(shuffle);
        return content;
    }

    @Test
    @DisplayName("HU107-CA1 · HU89: una pregunta dada de baja no entra en la revision del contenido")
    void aDeletedQuestionDoesNotChangeTheRevision() {
        final ContentEntity withoutIt = content(false);
        withoutIt.addItem(version(1L), 1, new BigDecimal("50.00"));
        final ContentEntity withDeleted = content(false);
        withDeleted.addItem(version(1L), 1, new BigDecimal("50.00"));
        withDeleted.addItem(version(2L), 2, new BigDecimal("50.00")).markDeleted(Instant.parse("2026-10-20T00:00:00Z"));

        assertEquals(ContentRevision.of(withoutIt), ContentRevision.of(withDeleted));
        assertEquals(1, ContentRevision.activeQuestions(withDeleted).size());
    }

    @Test
    @DisplayName("HU107-CA1 · HU89: el puntaje de una pregunta se normaliza a 2 decimales y uno ausente no es cero")
    void questionPointsAreNormalizedAndAMissingOneIsNotZero() {
        final ContentEntity fifty = content(false);
        fifty.addItem(version(1L), 1, new BigDecimal("50"));
        final ContentEntity fiftyWithDecimals = content(false);
        fiftyWithDecimals.addItem(version(1L), 1, new BigDecimal("50.00"));
        final ContentEntity zero = content(false);
        zero.addItem(version(1L), 1, BigDecimal.ZERO);
        final ContentEntity absent = content(false);
        absent.addItem(version(1L), 1, null);

        assertEquals(ContentRevision.of(fifty), ContentRevision.of(fiftyWithDecimals));
        assertNotEquals(ContentRevision.of(zero), ContentRevision.of(absent));
    }

    private static ItemVersionEntity version(final long id) {
        final ItemVersionEntity version = new ItemVersionEntity();
        version.setId(id);
        return version;
    }

    /**
     * HU89, HU100 - Casos borde del hash de revision del contenido: determinismo, que lo cambia
     * y que no lo puede cambiar.
     */
    @Nested
    @DisplayName("casos borde")
    class EdgeCases {

        private static final Instant DELETED_AT = Instant.parse("2026-11-01T00:00:00Z");

        private static ContentEntity content() {
            final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), "teacher",
                    Instant.parse("2026-10-19T00:00:00Z"));
            content.setCorrection(CorrectionMode.IMMEDIATE);
            content.setTotalPoints(new BigDecimal("100"));
            return content;
        }

        private static ItemVersionEntity version(final long id) {
            final ItemVersionEntity version = new ItemVersionEntity();
            version.setId(id);
            return version;
        }

        private static String revision(final ContentEntity content) {
            return ContentRevision.of(content);
        }

        @Test
        @DisplayName("es una clase utilitaria no instanciable")
        void utilityClass() throws Exception {
            assertThat(Modifier.isFinal(ContentRevision.class.getModifiers())).isTrue();
            final Constructor<ContentRevision> constructor = ContentRevision.class.getDeclaredConstructor();
            assertThat(Modifier.isPrivate(constructor.getModifiers())).isTrue();
            constructor.setAccessible(true);
            assertThat(constructor.newInstance()).isNotNull();
        }

        @Nested
        @DisplayName("formato y determinismo")
        class Format {

            @Test
            @DisplayName("es sha256: seguido de 64 caracteres hexa en minuscula")
            void format() {
                assertThat(revision(content())).matches("sha256:[0-9a-f]{64}");
            }

            @Test
            @DisplayName("el mismo contenido da siempre la misma revision")
            void deterministic() {
                final ContentEntity content = content();
                content.addItem(version(1L), 1, new BigDecimal("10"));
                final String first = revision(content);
                for (int i = 0; i < 50; i++) {
                    assertThat(revision(content)).isEqualTo(first);
                }
            }

            @Test
            @DisplayName("un contenido vacio tiene revision")
            void emptyContent() {
                assertThat(revision(content())).startsWith(ContentRevision.PREFIX);
            }

            @Test
            @DisplayName("calcularla no modifica el contenido")
            void noMutation() {
                final ContentEntity content = content();
                content.addItem(version(2L), 2, BigDecimal.ONE);
                content.addItem(version(1L), 1, BigDecimal.ONE);
                revision(content);
                assertThat(content.getItems()).extracting(ContentItemEntity::getOrder).containsExactly(2, 1);
            }
        }

        @Nested
        @DisplayName("que no la puede cambiar")
        class Stable {

            @Test
            @DisplayName("el id del contenido, el docente y la fecha de creacion")
            void identityIgnored() {
                final ContentEntity a = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), "teacher-a",
                        Instant.parse("2020-01-01T00:00:00Z"));
                final ContentEntity b = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), "teacher-b",
                        Instant.parse("2030-01-01T00:00:00Z"));
                for (final ContentEntity c : new ContentEntity[]{a, b}) {
                    c.setCorrection(CorrectionMode.IMMEDIATE);
                    c.setTotalPoints(new BigDecimal("100"));
                }
                assertThat(revision(a)).isEqualTo(revision(b));
            }

            @Test
            @DisplayName("el orden en que se agregaron las preguntas")
            void insertionOrder() {
                final ContentEntity a = content();
                a.addItem(version(1L), 1, BigDecimal.TEN);
                a.addItem(version(2L), 2, BigDecimal.TEN);
                final ContentEntity b = content();
                b.addItem(version(2L), 2, BigDecimal.TEN);
                b.addItem(version(1L), 1, BigDecimal.TEN);
                assertThat(revision(a)).isEqualTo(revision(b));
            }

            @Test
            @DisplayName("ceros finales en el puntaje total")
            void totalScale() {
                final ContentEntity a = content();
                a.setTotalPoints(new BigDecimal("100"));
                final ContentEntity b = content();
                b.setTotalPoints(new BigDecimal("100.000"));
                assertThat(revision(a)).isEqualTo(revision(b));
            }

            @Test
            @DisplayName("puntajes que redondean igual a 2 decimales (HALF_UP)")
            void questionRounding() {
                final ContentEntity a = content();
                a.addItem(version(1L), 1, new BigDecimal("33.334"));
                final ContentEntity b = content();
                b.addItem(version(1L), 1, new BigDecimal("33.33"));
                assertThat(revision(a)).isEqualTo(revision(b));
            }

            @Test
            @DisplayName("la mitad redondea hacia arriba: 0.005 es 0.01")
            void halfUp() {
                final ContentEntity a = content();
                a.addItem(version(1L), 1, new BigDecimal("0.005"));
                final ContentEntity b = content();
                b.addItem(version(1L), 1, new BigDecimal("0.01"));
                assertThat(revision(a)).isEqualTo(revision(b));
            }

            @Test
            @DisplayName("una regla de sorteo dada de baja")
            void deletedDrawRule() {
                final ContentEntity a = content();
                final ContentEntity b = content();
                b.addDrawRule(1, 2).markDeleted(DELETED_AT);
                assertThat(revision(a)).isEqualTo(revision(b));
            }

            @Test
            @DisplayName("Reparto equitativo: una regla al azar conserva la revision previa, y los desplazamientos no entran")
            void randomRuleAndOffsets() {
                final ContentEntity a = content();
                a.addItem(version(1L), 1, BigDecimal.ONE).setDrawRule(a.addDrawRule(1, 1));
                final ContentEntity b = content();
                final ContentItemEntity item = b.addItem(version(1L), 1, BigDecimal.ONE);
                item.setDrawRule(b.addDrawRule(1, 1, DistributionMode.RANDOM));
                item.setDistributionOffset(20);
                assertThat(revision(a)).isEqualTo(revision(b));
            }

            @Test
            @DisplayName("shuffle=false conserva la revision previa a HU100")
            void shuffleOff() {
                final ContentEntity a = content();
                final ContentEntity b = content();
                b.setShuffleQuestions(false);
                assertThat(revision(a)).isEqualTo(revision(b));
            }
        }

        @Nested
        @DisplayName("que la cambia")
        class Changes {

            @Test
            @DisplayName("el modo de correccion")
            void correction() {
                final ContentEntity a = content();
                final ContentEntity b = content();
                b.setCorrection(null);
                assertThat(revision(a)).isNotEqualTo(revision(b));
            }

            @Test
            @DisplayName("el puntaje total")
            void total() {
                final ContentEntity a = content();
                final ContentEntity b = content();
                b.setTotalPoints(new BigDecimal("100.01"));
                assertThat(revision(a)).isNotEqualTo(revision(b));
            }

            @Test
            @DisplayName("un total ausente no es cero")
            void nullTotal() {
                final ContentEntity a = content();
                a.setTotalPoints(null);
                final ContentEntity b = content();
                b.setTotalPoints(BigDecimal.ZERO);
                assertThat(revision(a)).isNotEqualTo(revision(b));
            }

            @Test
            @DisplayName("la opcion de orden aleatorio")
            void shuffle() {
                final ContentEntity a = content();
                final ContentEntity b = content();
                b.setShuffleQuestions(true);
                assertThat(revision(a)).isNotEqualTo(revision(b));
            }

            @Test
            @DisplayName("agregar una pregunta")
            void addQuestion() {
                final ContentEntity a = content();
                final ContentEntity b = content();
                b.addItem(version(1L), 1, BigDecimal.ONE);
                assertThat(revision(a)).isNotEqualTo(revision(b));
            }

            @Test
            @DisplayName("la version de una pregunta (una edicion)")
            void questionVersion() {
                final ContentEntity a = content();
                a.addItem(version(1L), 1, BigDecimal.ONE);
                final ContentEntity b = content();
                b.addItem(version(2L), 1, BigDecimal.ONE);
                assertThat(revision(a)).isNotEqualTo(revision(b));
            }

            @Test
            @DisplayName("el puntaje de una pregunta")
            void questionPoints() {
                final ContentEntity a = content();
                a.addItem(version(1L), 1, new BigDecimal("50.00"));
                final ContentEntity b = content();
                b.addItem(version(1L), 1, new BigDecimal("50.01"));
                assertThat(revision(a)).isNotEqualTo(revision(b));
            }

            @Test
            @DisplayName("intercambiar el orden de dos preguntas")
            void swapOrder() {
                final ContentEntity a = content();
                a.addItem(version(1L), 1, BigDecimal.ONE);
                a.addItem(version(2L), 2, BigDecimal.ONE);
                final ContentEntity b = content();
                b.addItem(version(1L), 2, BigDecimal.ONE);
                b.addItem(version(2L), 1, BigDecimal.ONE);
                assertThat(revision(a)).isNotEqualTo(revision(b));
            }

            @Test
            @DisplayName("intercambiar el puntaje de dos preguntas")
            void swapPoints() {
                final ContentEntity a = content();
                a.addItem(version(1L), 1, new BigDecimal("30"));
                a.addItem(version(2L), 2, new BigDecimal("70"));
                final ContentEntity b = content();
                b.addItem(version(1L), 1, new BigDecimal("70"));
                b.addItem(version(2L), 2, new BigDecimal("30"));
                assertThat(revision(a)).isNotEqualTo(revision(b));
            }

            @Test
            @DisplayName("una regla de sorteo activa y su cantidad")
            void drawRule() {
                final ContentEntity none = content();
                final ContentEntity two = content();
                two.addDrawRule(1, 2);
                final ContentEntity three = content();
                three.addDrawRule(1, 3);
                assertThat(revision(none)).isNotEqualTo(revision(two));
                assertThat(revision(two)).isNotEqualTo(revision(three));
            }

            @Test
            @DisplayName("Reparto equitativo: pasar una regla de al azar a equitativa")
            void balancedRule() {
                final ContentEntity random = content();
                random.addDrawRule(1, 2, DistributionMode.RANDOM);
                final ContentEntity balanced = content();
                balanced.addDrawRule(1, 2, DistributionMode.BALANCED);
                assertThat(revision(random)).isNotEqualTo(revision(balanced));
            }

            @Test
            @DisplayName("asignar una pregunta a una regla de sorteo")
            void questionInRule() {
                final ContentEntity a = content();
                final ContentDrawRuleEntity ruleA = a.addDrawRule(1, 1);
                a.addItem(version(1L), 1, BigDecimal.ONE);
                final ContentEntity b = content();
                final ContentDrawRuleEntity ruleB = b.addDrawRule(1, 1);
                b.addItem(version(1L), 1, BigDecimal.ONE).setDrawRule(ruleB);
                assertThat(ruleA).isNotNull();
                assertThat(revision(a)).isNotEqualTo(revision(b));
            }
        }

        @Nested
        @DisplayName("activeQuestions")
        class ActiveQuestions {

            @Test
            @DisplayName("un contenido vacio da una lista vacia")
            void empty() {
                assertThat(ContentRevision.activeQuestions(content())).isEmpty();
            }

            @Test
            @DisplayName("ordena por orden sin importar como se agregaron")
            void sorted() {
                final ContentEntity content = content();
                content.addItem(version(3L), 3, BigDecimal.ONE);
                content.addItem(version(1L), 1, BigDecimal.ONE);
                content.addItem(version(2L), 2, BigDecimal.ONE);
                assertThat(ContentRevision.activeQuestions(content))
                        .extracting(ContentItemEntity::getOrder).containsExactly(1, 2, 3);
            }

            @Test
            @DisplayName("saltea las preguntas dadas de baja")
            void skipsDeleted() {
                final ContentEntity content = content();
                content.addItem(version(1L), 1, BigDecimal.ONE).markDeleted(DELETED_AT);
                content.addItem(version(2L), 2, BigDecimal.ONE);
                assertThat(ContentRevision.activeQuestions(content))
                        .extracting(ContentItemEntity::getOrder).containsExactly(2);
            }

            @Test
            @DisplayName("todas dadas de baja dan la misma revision que vacio")
            void allDeleted() {
                final ContentEntity content = content();
                content.addItem(version(1L), 1, BigDecimal.ONE).markDeleted(DELETED_AT);
                assertThat(ContentRevision.activeQuestions(content)).isEmpty();
                assertThat(revision(content)).isEqualTo(revision(content()));
            }

            @Test
            @DisplayName("la lista devuelta no se puede modificar")
            void unmodifiable() {
                final ContentEntity content = content();
                content.addItem(version(1L), 1, BigDecimal.ONE);
                final var list = ContentRevision.activeQuestions(content);
                assertThatThrownBy(list::clear)
                        .isInstanceOf(UnsupportedOperationException.class);
            }
        }
    }
}
