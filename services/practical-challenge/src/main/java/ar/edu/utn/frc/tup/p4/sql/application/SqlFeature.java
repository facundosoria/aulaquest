package ar.edu.utn.frc.tup.p4.sql.application;

import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.UnsupportedLanguageException;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlProperties;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * The switch of the SQL challenges, {@code app.sql.enabled}. It is off by
 * default, like a language that is not confirmed yet: while it is off, an
 * SQL_QUERY challenge can neither be created nor opened, and the answer is the
 * same 422 {@code unsupported-language} a switched-off language gets.
 */
@Component
public class SqlFeature {

    /**
     * Whether the feature is on.
     */
    private final boolean enabled;

    /**
     * The languages served by a toolchain, for the body of the error.
     */
    private final List<String> servedLanguages;

    /**
     * Creates the switch.
     * @param properties the settings
     * @param toolchains the enabled toolchains
     */
    @Autowired
    public SqlFeature(SqlProperties properties, ToolchainRegistry toolchains) {
        this(properties.enabled(), toolchains.enabledLanguages().stream().map(ProgrammingLanguage::name).toList());
    }

    private SqlFeature(boolean isEnabled, List<String> served) {
        this.enabled = isEnabled;
        this.servedLanguages = List.copyOf(served);
    }

    /**
     * A switch that is off, for callers built without the SQL module.
     * @return the disabled switch
     */
    public static SqlFeature disabled() {
        return new SqlFeature(false, List.of(ProgrammingLanguage.JAVA.name()));
    }

    /**
     * Tells whether the SQL challenges are on.
     * @return true when they are
     */
    public boolean isEnabled() {
        return enabled;
    }

    /**
     * Requires the SQL challenges to be on.
     * @throws UnsupportedLanguageException when they are off
     */
    public void requireEnabled() {
        if (!enabled) {
            throw new UnsupportedLanguageException(ProgrammingLanguage.SQL.name(), servedLanguages,
                    "The SQL challenges are not enabled in this deployment");
        }
    }
}
