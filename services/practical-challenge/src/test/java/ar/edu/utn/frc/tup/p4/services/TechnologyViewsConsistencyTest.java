package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendStackAvailabilityPort;
import ar.edu.utn.frc.tup.p4.dtos.PracticalTechnologyResponse;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TechnologyDefinition;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TechnologyDefinitions;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TypeScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.sql.application.SqlFeature;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlTestProperties;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The catalog keeps C# and SQL visible while the other entries retain their deployment rules. */
class TechnologyViewsConsistencyTest {

    private static final FrontendStackAvailabilityPort NO_FRONTEND = language -> List.of(FrontendKind.NONE);

    @Test
    void everyStandaloneLanguageIsAvailableOnlyWhenItsSwitchIsOn() {
        ToolchainRegistry registry = registry(allSettings());
        SqlFeature sql = new SqlFeature(SqlTestProperties.enabled(), registry);

        List<String> available = new PracticalTechnologyCatalogService(registry, sql, allSettings()).catalog()
                .technologies().stream().filter(PracticalTechnologyResponse::available)
                .filter(entry -> entry.framework() == null)
                .map(entry -> entry.technology().toUpperCase(Locale.ROOT)).toList();

        assertThat(available).containsExactlyInAnyOrder("JAVA", "JAVASCRIPT", "TYPESCRIPT", "CSHARP", "SQL");
    }

    @Test
    void csharpAndSqlRemainVisibleWhenOnlyJavaIsEnabled() {
        ToolchainRegistry registry = registry(ToolchainProperties.none());

        List<String> available = new PracticalTechnologyCatalogService(registry, SqlFeature.disabled(), NO_FRONTEND)
                .catalog().technologies().stream().filter(PracticalTechnologyResponse::available)
                .map(PracticalTechnologyResponse::id).toList();

        assertThat(available).containsExactly("java", "sql-query", "csharp");
    }

    @Test
    void theCatalogIsBuiltFromTheDefinitionsWithoutExtraOrMissingEntries() {
        List<String> ids = new PracticalTechnologyCatalogService(registry(allSettings()), SqlFeature.disabled(),
                NO_FRONTEND).catalog().technologies().stream().map(PracticalTechnologyResponse::id).toList();

        assertThat(ids).isEqualTo(TechnologyDefinitions.all().stream().map(TechnologyDefinition::id).toList());
    }

    private static ToolchainRegistry registry(ToolchainProperties properties) {
        return new ToolchainRegistry(List.of(new JavaToolchainModule(), new JavaScriptToolchainModule(),
                new TypeScriptToolchainModule(), new CSharpToolchainModule()), properties);
    }

    private static ToolchainProperties allSettings() {
        ToolchainProperties.Settings javascript = new ToolchainProperties.Settings();
        javascript.setEnabled(true);
        ToolchainProperties.Settings typescript = new ToolchainProperties.Settings();
        typescript.setEnabled(true);
        typescript.setBaseTemplateRepository("course/typescript-template");
        ToolchainProperties.Settings csharp = new ToolchainProperties.Settings();
        csharp.setEnabled(true);
        csharp.setSandboxProfileId("dotnet10-mstest");
        csharp.setBaseTemplateRepository("course/csharp-template");
        csharp.setBaseTemplateCommitSha("0123456789abcdef0123456789abcdef01234567");
        return ToolchainProperties.of(Map.of("javascript", javascript, "typescript", typescript, "csharp", csharp));
    }
}
