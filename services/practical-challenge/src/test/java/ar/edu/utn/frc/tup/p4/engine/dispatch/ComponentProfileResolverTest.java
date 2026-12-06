package ar.edu.utn.frc.tup.p4.engine.dispatch;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.composition.domain.WebStackContract;
import ar.edu.utn.frc.tup.p4.composition.infrastructure.WebStackProperties;
import ar.edu.utn.frc.tup.p4.engine.dispatch.ComponentProfileResolver.ComponentProfile;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/** The profile of the job and the profile of each component come from one place. */
class ComponentProfileResolverTest {

    private static final ComponentProfileResolver ON = resolver(true);

    @Test
    void aServiceOfAnotherLanguageNeverDecidesTheProfileOfTheJob() {
        CompositionDocument composition = composition(component("api", "java", "spring-boot"));

        assertThat(ON.serviceProfileOf(ProgrammingLanguage.JAVASCRIPT, composition)).isEmpty();
        assertThat(ON.serviceProfileOf(ProgrammingLanguage.CSHARP, composition)).isEmpty();
    }

    @Test
    void aServiceOfTheLanguageOfTheChallengeDecidesTheProfileOfTheJobAsBefore() {
        CompositionDocument composition = composition(component("api", "java", "spring-boot"));

        assertThat(ON.serviceProfileOf(ProgrammingLanguage.JAVA, composition)).contains("java21-spring");
        assertThat(ON.serviceProfileOf(null, composition)).contains("java21-spring");
        assertThat(resolver(false).serviceProfileOf(ProgrammingLanguage.JAVA, composition)).isEmpty();
    }

    @Test
    void aConsoleStackIsNeverTheProfileOfTheJob() {
        assertThat(ON.serviceProfileOf(ProgrammingLanguage.JAVASCRIPT,
                composition(component("scripts", "javascript", "javascript-console")))).isEmpty();
    }

    @Test
    void eachComponentIsGradedWithTheProfileOfItsStackAndAStacklessOneWithThePrimary() {
        CompositionDocument composition = composition(component("api", "java", "spring-boot"),
                component("scripts", "javascript", "javascript-console"), component("lib", "javascript", null));

        assertThat(ON.profilesOf(composition, List.of("api", "scripts", "lib", "ghost"), Optional.of("node22-vitest")))
                .containsExactly(new ComponentProfile("api", "spring-boot", "java21-spring"),
                        new ComponentProfile("scripts", "javascript-console", "node22-vitest"),
                        new ComponentProfile("lib", null, "node22-vitest"));
    }

    @Test
    void aStackOutsideTheContractHasNoProfile() {
        assertThat(ON.profilesOf(composition(component("x", "java", "cobol")), List.of("x"), Optional.of("p")))
                .containsExactly(new ComponentProfile("x", "cobol", null));
    }

    @Test
    void everyComponentRunsThePrimaryProfileWhenStacksDoNotTravel() {
        assertThat(resolver(false).profilesOf(composition(component("api", "java", "spring-boot")), List.of("api"),
                Optional.of("java21-junit"))).containsExactly(new ComponentProfile("api", "spring-boot",
                        "java21-junit", "java21-spring", false));
    }

    @Test
    void aStacklessComponentOfAnotherLanguageNeedsAStackOfItsOwn() {
        CompositionDocument composition = composition(component("api", "java", null),
                component("scripts", "javascript", null), component("typed", "javascript", "javascript-console"));

        assertThat(ON.profilesOf(composition, List.of("api", "scripts", "typed"), Optional.of("java21-junit"),
                ProgrammingLanguage.JAVA)).containsExactly(
                        new ComponentProfile("api", null, "java21-junit", null, false),
                        new ComponentProfile("scripts", null, "java21-junit", null, true),
                        new ComponentProfile("typed", "javascript-console", "node22-vitest", "node22-vitest", false));
    }

    @Test
    void noComponentNeedsAStackWhenTheLanguageOfTheChallengeIsUnknown() {
        assertThat(ON.profilesOf(composition(component("scripts", "javascript", null)), List.of("scripts"),
                Optional.of("java21-junit"), null)).extracting(ComponentProfile::stackRequired)
                .containsExactly(false);
    }

    @Test
    void aComponentSelectedTwiceIsListedOnce() {
        assertThat(ON.profilesOf(composition(component("api", "java", null)), List.of("api", "api", "api"),
                Optional.of("java21-junit"), ProgrammingLanguage.JAVA)).hasSize(1);
    }

    @Test
    void theStackProfileIsReadEvenWhenStacksDoNotTravel() {
        assertThat(resolver(false).declaredProfileOf(component("api", "java", "spring-boot")))
                .contains("java21-spring");
        assertThat(resolver(false).declaredProfileOf(component("lib", "java", null))).isEmpty();
        assertThat(resolver(false).declaredProfileOf(component("x", "java", "cobol"))).isEmpty();
    }

    @Test
    void theLegacyConsoleStacksOfTheContractGradeAForeignComponentWithItsOwnProfile() throws java.io.IOException {
        WebStackContract real;
        try (java.io.InputStream in = getClass().getResourceAsStream("/fullstack/web-stacks-v1.json")) {
            real = ar.edu.utn.frc.tup.p4.composition.application.WebStackContractReader.parse(in.readAllBytes());
        }
        WebStackProperties properties = new WebStackProperties();
        properties.setDispatchComponentStacks(true);
        ComponentProfileResolver realProfiles = new ComponentStackDispatch(properties,
                id -> real.stacks().stream().filter(stack -> stack.id().equals(id)).findFirst()).profiles();
        CompositionDocument composition = composition(component("api", "java", "java-console"),
                component("tool", "csharp", "csharp-console"), component("bare", "csharp", null));

        assertThat(realProfiles.profilesOf(composition, List.of("api", "tool", "bare"), Optional.of("java21-junit"),
                ProgrammingLanguage.JAVA)).containsExactly(
                        new ComponentProfile("api", "java-console", "java21-junit", "java21-junit", false),
                        new ComponentProfile("tool", "csharp-console", "dotnet10-mstest", "dotnet10-mstest", false),
                        new ComponentProfile("bare", null, "java21-junit", null, true));
    }

    private static ComponentProfileResolver resolver(boolean dispatch) {
        WebStackProperties properties = new WebStackProperties();
        properties.setDispatchComponentStacks(dispatch);
        return new ComponentStackDispatch(properties, id -> switch (id) {
            case "spring-boot" -> Optional.of(new WebStackContract.Stack("spring-boot", "java", "spring_boot", "none",
                    "HTTP_SERVICE", ".", 8080, null, null, null, null, "java21-spring", "PLANNED"));
            case "javascript-console" -> Optional.of(new WebStackContract.Stack("javascript-console", "javascript",
                    "none", "none", "CONSOLE", null, null, null, null, null, null, "node22-vitest", "PLANNED"));
            default -> Optional.empty();
        }).profiles();
    }

    private static CompositionDocument composition(Component... components) {
        return new CompositionDocument(CompositionDocument.VERSION, 1, List.of(components));
    }

    private static Component component(String id, String technology, String stackId) {
        return new Component(id, technology, null, ExecutionFunction.BACKEND,
                stackId != null && stackId.endsWith("console") ? ExecutionMode.CONSOLE : ExecutionMode.HTTP_SERVICE,
                "components/" + id, List.of(), List.of(), List.of(), stackId, null);
    }
}
