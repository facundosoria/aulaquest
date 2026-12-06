package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.InvalidRepositoryNameException;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ChallengeRepositorySlugTest {

    @Test
    void buildsTheBaseNameFromTheTitleAndLowercaseLogin() {
        assertThat(ChallengeRepositorySlug.templateName("Suma de enteros", "Profesor-1", 1))
                .isEqualTo("suma-de-enteros-profesor-1");
    }

    @Test
    void stripsAccentsAndUnicodeMarks() {
        assertThat(ChallengeRepositorySlug.templateName("Árboles y Números", "prof", 1))
                .isEqualTo("arboles-y-numeros-prof");
        assertThat(ChallengeRepositorySlug.templateName("Coração ção", "prof", 1))
                .isEqualTo("coracao-cao-prof");
    }

    @Test
    void appendsOnlyTheCollisionOrdinalAfterTheLogin() {
        assertThat(ChallengeRepositorySlug.templateName("Repetido", "prof", 2))
                .isEqualTo("repetido-prof-2");
        assertThat(ChallengeRepositorySlug.templateName("Repetido", "prof", 10))
                .isEqualTo("repetido-prof-10");
    }

    @Test
    void keepsALiteralTrailingNumberInTheTitle() {
        assertThat(ChallengeRepositorySlug.templateName("Practico 2", "prof", 1))
                .isEqualTo("practico-2-prof");
        assertThat(ChallengeRepositorySlug.templateName("Practico 2", "prof", 2))
                .isEqualTo("practico-2-prof-2");
    }

    @Test
    void truncatesOnlyTheTitleToFitSeventyFiveCharacters() {
        String name = ChallengeRepositorySlug.templateName("a".repeat(500), "a".repeat(39), 100);

        assertThat(name).hasSize(75);
        assertThat(name).endsWith("-" + "a".repeat(39) + "-100");
    }

    @Test
    void removesAHyphenLeftByTruncation() {
        String title = "a".repeat(64) + " " + "b".repeat(10);
        String name = ChallengeRepositorySlug.templateName(title, "professor", 1);

        assertThat(name).doesNotContain("--");
        assertThat(name).hasSizeLessThanOrEqualTo(75);
    }

    @Test
    void neverTruncatesTheLogin() {
        String login = "a".repeat(39);
        String name = ChallengeRepositorySlug.templateName("title", login, 1);

        assertThat(name).endsWith("-" + login);
    }

    @Test
    void rejectsTitlesWithoutUsableCharacters() {
        assertThatThrownBy(() -> ChallengeRepositorySlug.templateName(null, "prof", 1))
                .isInstanceOf(InvalidRepositoryNameException.class);
        assertThatThrownBy(() -> ChallengeRepositorySlug.templateName("!!! ???", "prof", 1))
                .isInstanceOf(InvalidRepositoryNameException.class);
    }

    @Test
    void rejectsInvalidLoginsAndOrdinals() {
        assertThatThrownBy(() -> ChallengeRepositorySlug.templateName("Title", null, 1))
                .isInstanceOf(InvalidRepositoryNameException.class);
        assertThatThrownBy(() -> ChallengeRepositorySlug.templateName("Title", "-prof", 1))
                .isInstanceOf(InvalidRepositoryNameException.class);
        assertThatThrownBy(() -> ChallengeRepositorySlug.templateName("Title", "a".repeat(40), 1))
                .isInstanceOf(InvalidRepositoryNameException.class);
        assertThatThrownBy(() -> ChallengeRepositorySlug.templateName("Title", "prof", 0))
                .isInstanceOf(InvalidRepositoryNameException.class);
    }

    @Test
    void keepsTheFullNormalizedTitleAsTheImmutableSeed() {
        assertThat(ChallengeRepositorySlug.titleSeed("  Árboles y Números  "))
                .isEqualTo("arboles-y-numeros");
    }
}
