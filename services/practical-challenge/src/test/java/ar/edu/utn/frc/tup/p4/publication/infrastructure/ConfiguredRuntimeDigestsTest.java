package ar.edu.utn.frc.tup.p4.publication.infrastructure;

import org.junit.jupiter.api.Test;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.mock.env.MockEnvironment;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Where a runtime digest may come from, and what is refused instead of guessed. */
class ConfiguredRuntimeDigestsTest {

    private static final String HEX_A = "a".repeat(64);
    private static final String DIGEST_A = "sha256:" + HEX_A;
    private static final String DIGEST_B = "sha256:" + "b".repeat(64);
    private static final String DIGEST_C = "sha256:" + "c".repeat(64);
    private static final String NODE_ALIAS = "app.assessment.stack.languages.javascript.toolchain-alias";
    private static final String NODE_IMAGE = "app.assessment.stack.languages.javascript.image";
    private static final String JAVA_ALIAS = "app.assessment.stack.toolchain-alias";
    private static final String JAVA_IMAGE = "app.assessment.stack.image";

    private static ConfiguredRuntimeDigests digests(MockEnvironment environment, String... explicit) {
        PublicationProperties properties = new PublicationProperties();
        for (int i = 0; i < explicit.length; i += 2) {
            properties.getRuntimeDigests().put(explicit[i], explicit[i + 1]);
        }
        return new ConfiguredRuntimeDigests(properties, environment);
    }

    private static MockEnvironment pinnedNode() {
        return new MockEnvironment().withProperty(NODE_ALIAS, "node").withProperty(NODE_IMAGE, "node@" + DIGEST_A);
    }

    @Test
    void nothingIsVerifiedWhenNothingIsConfigured() {
        ConfiguredRuntimeDigests source = digests(new MockEnvironment());

        for (String runtime : new String[] {"java", "node", "dotnet", "sql-query", "unknown"}) {
            assertThat(source.verifiedDigest(runtime)).as(runtime).isEmpty();
        }
    }

    @Test
    void anExplicitDigestIsVerifiedForAnyRuntimeIncludingOnesWithoutAStackImage() {
        assertThat(digests(new MockEnvironment(), "sql-query", DIGEST_A).verifiedDigest("sql-query"))
                .contains(DIGEST_A);
    }

    @Test
    void theDigestOfEachPinnedStackImageIsReusedForItsRuntime() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty(JAVA_ALIAS, "maven").withProperty(JAVA_IMAGE, "maven@" + DIGEST_A)
                .withProperty(NODE_ALIAS, "node").withProperty(NODE_IMAGE, "node@" + DIGEST_B)
                .withProperty("app.assessment.stack.languages.csharp.toolchain-alias", "dotnet")
                .withProperty("app.assessment.stack.languages.csharp.image", "ghcr.io/org/dotnet@" + DIGEST_C);
        ConfiguredRuntimeDigests source = digests(environment);

        assertThat(source.verifiedDigest("java")).contains(DIGEST_A);
        assertThat(source.verifiedDigest("node")).contains(DIGEST_B);
        assertThat(source.verifiedDigest("dotnet")).contains(DIGEST_C);
        assertThat(source.verifiedDigest("sql-query")).isEmpty();
    }

    @Test
    void typeScriptAndAngularFreezeTheDigestOfTheTypeScriptSectionNotTheJavaScriptOne() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty(NODE_ALIAS, "node").withProperty(NODE_IMAGE, "node@" + DIGEST_B)
                .withProperty("app.assessment.stack.languages.typescript.toolchain-alias", "node")
                .withProperty("app.assessment.stack.languages.typescript.image", "node-ts@" + DIGEST_C);
        ConfiguredRuntimeDigests source = digests(environment);

        assertThat(source.verifiedDigest("node", "angular")).contains(DIGEST_C);
        assertThat(source.verifiedDigest("node", "typescript")).contains(DIGEST_C);
        assertThat(source.verifiedDigest("node", "javascript")).contains(DIGEST_B);
        assertThat(source.verifiedDigest("node", null)).contains(DIGEST_B);
        assertThat(source.verifiedDigest("node")).contains(DIGEST_B);
    }

    @Test
    void anExplicitDigestMustAgreeWithTheSectionTheTechnologyRunsIn() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty(NODE_ALIAS, "node").withProperty(NODE_IMAGE, "node@" + DIGEST_B)
                .withProperty("app.assessment.stack.languages.typescript.toolchain-alias", "node")
                .withProperty("app.assessment.stack.languages.typescript.image", "node-ts@" + DIGEST_C);

        assertThat(digests(environment, "node", DIGEST_C).verifiedDigest("node", "angular")).contains(DIGEST_C);
        assertThat(digests(environment, "node", DIGEST_C).verifiedDigest("node", "javascript")).isEmpty();
    }

    @Test
    void relaxedEnvironmentVariableNamesBindLikeTheStackDoes() {
        MockEnvironment environment = new MockEnvironment();
        environment.getPropertySources().addFirst(new SystemEnvironmentPropertySource("systemEnvironment", Map.of(
                "APP_ASSESSMENT_STACK_LANGUAGES_JAVASCRIPT_TOOLCHAINALIAS", "node",
                "APP_ASSESSMENT_STACK_LANGUAGES_JAVASCRIPT_IMAGE", "node@" + DIGEST_B)));

        assertThat(digests(environment).verifiedDigest("node")).contains(DIGEST_B);
    }

    @Test
    void aStackImageThatIsNotPinnedByDigestIsNeverTurnedIntoOne() {
        for (String image : new String[] {"", "maven:3.9", "maven@sha256:" + "a".repeat(63),
                "maven@sha256:" + "A".repeat(64), "maven@" + DIGEST_A + " ", "@" + DIGEST_A,
                "maven@sha512:" + "a".repeat(128)}) {
            MockEnvironment environment = new MockEnvironment()
                    .withProperty(JAVA_ALIAS, "maven").withProperty(JAVA_IMAGE, image);

            assertThat(digests(environment).verifiedDigest("java")).as(image).isEmpty();
        }
    }

    @Test
    void aStackImageOfAnotherToolchainAliasDoesNotVerifyTheRuntime() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty(JAVA_ALIAS, "gradle").withProperty(JAVA_IMAGE, "gradle@" + DIGEST_A);

        assertThat(digests(environment).verifiedDigest("java")).isEmpty();
    }

    @Test
    void aMalformedExplicitDigestIsRefusedEvenWhenTheStackImageIsPinned() {
        for (String malformed : new String[] {"latest", "sha256:abc", "sha256:" + "A".repeat(64), HEX_A,
                DIGEST_A + "\n"}) {
            assertThat(digests(pinnedNode(), "node", malformed).verifiedDigest("node")).as(malformed).isEmpty();
        }
    }

    @Test
    void anExplicitDigestThatDisagreesWithThePinnedStackImageIsRefused() {
        assertThat(digests(pinnedNode(), "node", DIGEST_B).verifiedDigest("node")).isEmpty();
        assertThat(digests(pinnedNode(), "node", DIGEST_A).verifiedDigest("node")).contains(DIGEST_A);
    }

    @Test
    void aBlankExplicitEntryFallsBackToTheStackImage() {
        assertThat(digests(pinnedNode(), "node", " ").verifiedDigest("node")).contains(DIGEST_A);
    }

    @Test
    void theFreezeIsOffAndNoDigestIsConfiguredByDefault() {
        PublicationProperties defaults = new PublicationProperties();

        assertThat(defaults.isFreezeEnabled()).isFalse();
        assertThat(defaults.getRuntimeDigests()).isEmpty();
    }
}
