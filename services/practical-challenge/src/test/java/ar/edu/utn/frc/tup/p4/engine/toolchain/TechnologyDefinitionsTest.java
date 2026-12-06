package ar.edu.utn.frc.tup.p4.engine.toolchain;

import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TechnologyDefinitionsTest {

    @Test
    void h2IsAPersistenceCapabilityOfTheJavaRuntimeNotAFrameworkNorALanguage() {
        TechnologyDefinition h2 = TechnologyDefinitions.byId("h2").orElseThrow();

        assertThat(h2.framework()).isNull();
        assertThat(h2.language()).isNull();
        assertThat(h2.isStandaloneLanguage()).isFalse();
        assertThat(h2.runtime()).isEqualTo("java");
        assertThat(h2.executionRoles()).containsExactly("BACKEND");
        assertThat(h2.capabilities()).containsExactly("PERSISTENCE", "H2");
        assertThat(h2.availability()).isEqualTo(TechnologyDefinition.Availability.H2_COMPOSITION);
        assertThat(TechnologyDefinitions.CATALOG_VERSION).isEqualTo(1);
    }

    @Test
    void listsTheStableIdentitiesInCatalogOrder() {
        assertThat(TechnologyDefinitions.all()).extracting(TechnologyDefinition::id)
                .containsExactly("java", "javascript", "sql-query", "typescript", "csharp", "angular", "h2");
        assertThat(TechnologyDefinitions.all()).extracting(TechnologyDefinition::version).containsOnly("1.0");
        assertThat(TechnologyDefinitions.CATALOG_VERSION).isEqualTo(1);
    }

    @Test
    void everyLanguageHasExactlyOneStandaloneDefinition() {
        for (ProgrammingLanguage language : ProgrammingLanguage.values()) {
            assertThat(TechnologyDefinitions.all()).as(language.name())
                    .filteredOn(definition -> definition.language() == language && definition.framework() == null)
                    .hasSize(1);
        }
    }

    @Test
    void aFrameworkEntryIsNotALanguageEntry() {
        TechnologyDefinition angular = TechnologyDefinitions.byId("angular").orElseThrow();

        assertThat(angular.framework()).isEqualTo("angular");
        assertThat(angular.technology()).isEqualTo("typescript");
        assertThat(angular.language()).isNull();
    }

    @Test
    void aRuntimeIsNeverALanguageOrAFramework() {
        assertThat(TechnologyDefinitions.byId("typescript").orElseThrow().runtime()).isEqualTo("node");
        assertThat(TechnologyDefinitions.byId("angular").orElseThrow().runtime()).isEqualTo("node");
        assertThat(TechnologyDefinitions.byId("javascript").orElseThrow().runtime()).isEqualTo("node");
        assertThat(TechnologyDefinitions.byId("csharp").orElseThrow().runtime()).isEqualTo("dotnet");
        assertThat(TechnologyDefinitions.all()).extracting(TechnologyDefinition::runtime)
                .doesNotContain("typescript", "javascript", "angular", "csharp");
    }

    @Test
    void authorizationRolesAreSeparateFromExecutionRoles() {
        assertThat(TechnologyDefinitions.all()).allSatisfy(definition -> {
            assertThat(definition.supportedRoles()).containsExactly("PROFESSOR", "STUDENT");
            assertThat(definition.executionRoles()).isSubsetOf("BACKEND", "FRONTEND", "BOTH");
        });
    }

    @Test
    void sqlQueryIsASeparateCapabilityOfTheSqlLanguage() {
        TechnologyDefinition sql = TechnologyDefinitions.byId("sql-query").orElseThrow();

        assertThat(sql.language()).isEqualTo(ProgrammingLanguage.SQL);
        assertThat(sql.capabilities()).containsExactly("SQL_QUERY");
        assertThat(TechnologyDefinitions.all()).filteredOn(definition -> definition != sql)
                .noneMatch(definition -> definition.capabilities().contains("SQL_QUERY"));
    }

    @Test
    void csharpIsStandaloneAlgorithmsOnlyAndClaimsNoAspNetOrFramework() {
        TechnologyDefinition csharp = TechnologyDefinitions.byId("csharp").orElseThrow();

        assertThat(csharp.framework()).isNull();
        assertThat(csharp.executionRoles()).containsExactly("BACKEND");
        assertThat(csharp.capabilities()).containsExactly("CODE");
        assertThat(TechnologyDefinitions.all()).extracting(TechnologyDefinition::id)
                .noneMatch(id -> id.contains("asp") || id.contains("dotnet") || id.contains("framework"));
    }
}
