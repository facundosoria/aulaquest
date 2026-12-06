package ar.edu.utn.frc.tup.p4.workspace.application;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ReadmeStatementTest {

    /** README of the sample challenge, with its section of planted bugs at the end. */
    private static final String SAMPLE = """
            # Biblioteca: préstamos y devoluciones

            Proyecto de ejemplo en Java 21.

            ## Cómo ejecutarlo

            ```
            mvn verify
            ```

            ## Qué hace el sistema

            - `util.FeeCalculator.calculateFee`: sin recargo hasta la fecha de vencimiento.

            ## Interruptores (switches) para romper el proyecto a propósito

            Todos están **apagados** por defecto.

            | ID | Archivo |
            |---|---|
            | FAIL-1 | `service/LibraryService.java` |

            Las suites ocultas (`tests/grading.yml`) suman 100 puntos.
            """;

    @Test
    void dropsTheSwitchesSectionOfTheSampleAndKeepsTheRest() {
        String statement = ReadmeStatement.derive(SAMPLE);

        assertThat(statement).startsWith("# Biblioteca: préstamos y devoluciones")
                .contains("## Cómo ejecutarlo", "## Qué hace el sistema", "util.FeeCalculator.calculateFee")
                .doesNotContain("Interruptores", "FAIL-1", "grading.yml", "apagados");
    }

    @Test
    void keepsAReadmeWithoutTheSection() {
        assertThat(ReadmeStatement.derive("# Title\n\nDo this.\n")).isEqualTo("# Title\n\nDo this.");
    }

    @Test
    void dropsTheSectionOnlyUntilTheNextHeadingOfTheSameOrHigherLevel() {
        String statement = ReadmeStatement.derive(
                "# T\n\n## Switches\n\nsecret\n\n### Detail\n\nmore secret\n\n## Rules\n\nkeep me\n");

        assertThat(statement).isEqualTo("# T\n\n## Rules\n\nkeep me");
    }

    @Test
    void matchesTheHeadingCaseInsensitivelyInSingularAndPlural() {
        assertThat(ReadmeStatement.derive("# T\n\nbody\n\n### INTERRUPTORES\n\nsecret\n")).isEqualTo("# T\n\nbody");
        assertThat(ReadmeStatement.derive("# T\n\nbody\n\n# The Switches\n\nsecret\n")).isEqualTo("# T\n\nbody");
        assertThat(ReadmeStatement.derive("# T\n\nbody\n\n## Interruptor\n\nsecret\n")).isEqualTo("# T\n\nbody");
        assertThat(ReadmeStatement.derive("# T\n\nbody\n\n## Switch\n\nsecret\n")).isEqualTo("# T\n\nbody");
    }

    @Test
    void doesNotTreatAHashInsideACodeFenceAsAHeading() {
        String statement = ReadmeStatement.derive(
                "# T\n\n## Switches\n\n```\n# not a heading\n```\n\nsecret\n\n## Rules\n\nkeep\n");

        assertThat(statement).isEqualTo("# T\n\n## Rules\n\nkeep");
    }

    @Test
    void doesNotMatchWordsThatOnlyContainTheKeyword() {
        assertThat(ReadmeStatement.derive("# T\n\n## Switchboard\n\nkeep\n")).contains("keep");
    }

    @Test
    void normalizesWindowsLineEndings() {
        assertThat(ReadmeStatement.derive("# T\r\n\r\n## Switches\r\n\r\nsecret\r\n\r\n## Rules\r\n\r\nkeep\r\n"))
                .isEqualTo("# T\n\n## Rules\n\nkeep");
    }

    @Test
    void recognizesAnAtxHeadingIndentedUpToThreeSpaces() {
        String statement = ReadmeStatement.derive("# T\n\nbody\n\n   ## Switches\n\nsecret\n\n## Rules\n\nkeep\n");

        assertThat(statement).isEqualTo("# T\n\nbody\n\n## Rules\n\nkeep");
    }

    @Test
    void anIndentedCodeBlockIsNotAHeading() {
        String statement = ReadmeStatement.derive("# T\n\nbody\n\n    ## Switches\n\nkeep\n");

        assertThat(statement).contains("## Switches", "keep");
    }

    @Test
    void recognizesSetextHeadingsToOpenAndToCloseAHiddenSection() {
        String statement = ReadmeStatement.derive(
                "Title\n=====\n\nbody\n\nSwitches\n--------\n\nsecret\n\nRules\n-----\n\nkeep\n");

        assertThat(statement).isEqualTo("Title\n=====\n\nbody\n\nRules\n-----\n\nkeep");
    }

    @Test
    void aSetextHeadingOfAHigherLevelClosesTheHiddenSection() {
        String statement = ReadmeStatement.derive(
                "# T\n\nbody\n\nSwitches\n--------\n\nsecret\n\nOther\n=====\n\nkeep\n");

        assertThat(statement).isEqualTo("# T\n\nbody\n\nOther\n=====\n\nkeep");
    }

    @Test
    void aThematicBreakAfterABlankLineIsNotAHeading() {
        String statement = ReadmeStatement.derive("# T\n\nbody\n\n---\n\n## Switches\n\nsecret\n");

        assertThat(statement).isEqualTo("# T\n\nbody\n\n---");
    }

    @Test
    void aTildeFenceHidesItsHashesAndClosesOnlyWithTheSameMarker() {
        String statement = ReadmeStatement.derive(
                "# T\n\n## Switches\n\n~~~\n```\n# not a heading\n~~~\n\nsecret\n\n## Rules\n\nkeep\n");

        assertThat(statement).isEqualTo("# T\n\n## Rules\n\nkeep");
    }

    @Test
    void aFenceClosesOnlyWithAtLeastAsManyMarkersAsItOpenedWith() {
        String statement = ReadmeStatement.derive(
                "# T\n\n## Switches\n\n````\n```\n# still code\n````\n\nsecret\n\n## Rules\n\nkeep\n");

        assertThat(statement).isEqualTo("# T\n\n## Rules\n\nkeep");
    }

    @Test
    void aOneLineFenceDoesNotInvertTheStateOfTheRestOfTheFile() {
        String statement = ReadmeStatement.derive("# T\n\n```x```\n\n## Switches\n\nsecret\n\n## Rules\n\nkeep\n");

        assertThat(statement).isEqualTo("# T\n\n```x```\n\n## Rules\n\nkeep");
    }

    @Test
    void anUnclosedFenceIsPlainTextAndDoesNotHideALaterSwitchesSection() {
        String statement = ReadmeStatement.derive("# T\n\n```\nbody\n\n## Switches\n\nsecret\n\n## Rules\n\nkeep\n");

        assertThat(statement).doesNotContain("secret").contains("keep");
    }

    @Test
    void returnsEmptyWhenNothingIsLeft() {
        assertThat(ReadmeStatement.derive(null)).isEmpty();
        assertThat(ReadmeStatement.derive("   \n")).isEmpty();
        assertThat(ReadmeStatement.derive("## Switches\n\nsecret\n")).isEmpty();
    }

    @Test
    void aResultWithNoBodyBeyondHeadingsIsEmpty() {
        assertThat(ReadmeStatement.derive("# Title")).isEmpty();
        assertThat(ReadmeStatement.derive("# Title\n\n## Switches\n\nsecret\n")).isEmpty();
        assertThat(ReadmeStatement.derive("# A\n\n## B\n")).isEmpty();
        assertThat(ReadmeStatement.derive("Title\n=====\n")).isEmpty();
    }

    @Test
    void aSingleLineOfBodyIsEnough() {
        assertThat(ReadmeStatement.derive("# Title\n\nDo this.")).isEqualTo("# Title\n\nDo this.");
    }

    /** README of a stack template, whose last section names the private files. */
    private static final String STACK_README = """
            # Spring Boot exercise template

            Implement `StudentService.namesStartingWith`.

            ## Commands

            ```bash
            mvn test
            ```

            ## Teacher-only material

            The `tests/` folder is not part of the student project:

            * `tests/grading.yml` is the grading contract of the platform;
            * `tests/reference/ar/edu/utn/student/StudentService.java` is the reference solution.

            ### Do not copy

            Never leave the reference solution in `src/main/java`.

            ## Example endpoints

            See `examples/EXAMPLES.md`.
            """;

    @Test
    void dropsTheTeacherOnlySectionThatNamesTheHiddenFiles() {
        String statement = ReadmeStatement.derive(STACK_README);

        assertThat(statement).contains("## Commands", "## Example endpoints", "namesStartingWith")
                .doesNotContain("Teacher-only", "grading.yml", "reference", "Do not copy");
    }

    @Test
    void dropsTeacherOnlyHeadingsInEitherLanguageAndSpelling() {
        assertThat(ReadmeStatement.derive("# T\n\nbody\n\n## teacher only\n\nsecret\n")).isEqualTo("# T\n\nbody");
        assertThat(ReadmeStatement.derive("# T\n\nbody\n\n## Material del docente\n\nsecret\n"))
                .isEqualTo("# T\n\nbody");
        assertThat(ReadmeStatement.derive("# T\n\nbody\n\n## Solo para docentes\n\nsecret\n"))
                .isEqualTo("# T\n\nbody");
    }

    @Test
    void keepsAHeadingThatOnlyMentionsTeachers() {
        assertThat(ReadmeStatement.derive("# T\n\n## Notes for teachers and students\n\nkeep\n"))
                .contains("keep");
    }
}
