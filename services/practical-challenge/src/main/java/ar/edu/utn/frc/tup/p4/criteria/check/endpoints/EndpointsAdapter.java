package ar.edu.utn.frc.tup.p4.criteria.check.endpoints;

import ar.edu.utn.frc.tup.p4.criteria.check.CheckInput;
import ar.edu.utn.frc.tup.p4.criteria.check.LanguageAdapter;
import ar.edu.utn.frc.tup.p4.criteria.check.csharp.CSharpProject;
import ar.edu.utn.frc.tup.p4.criteria.check.endpoints.Routes.Endpoint;
import ar.edu.utn.frc.tup.p4.criteria.check.endpoints.Routes.Route;
import ar.edu.utn.frc.tup.p4.criteria.check.endpoints.Routes.Scan;
import ar.edu.utn.frc.tup.p4.criteria.check.java.JavaProject;
import ar.edu.utn.frc.tup.p4.criteria.model.Applicability;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionOutcome;
import ar.edu.utn.frc.tup.p4.criteria.model.Evidence;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalysisUnavailableException;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Checks that a web backend declares the endpoints the rubric asks for. It reads the routes from the code (Spring
 * and the JDK server in Java, minimal APIs and controllers in C#) and scores the proportion of endpoints found.
 * The evidence lists the missing ones; where each one was found goes in the interpretation, with file and line.
 * If some routes could not be resolved, coverage is partial, and it says so.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidFieldNameMatchingMethodName"})
public final class EndpointsAdapter implements LanguageAdapter {

    /** Maximum score. */
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /** Score decimals. */
    private static final int SCALE = 2;

    /** Language this adapter reads. */
    private final ProgrammingLanguage language;

    /**
     * Creates the adapter of a language.
     * @param readLanguage JAVA or CSHARP
     */
    public EndpointsAdapter(ProgrammingLanguage readLanguage) {
        this.language = readLanguage;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ProgrammingLanguage language() {
        return language;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Applicability applicability() {
        return Applicability.APPLICABLE;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String note() {
        return "";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public CriterionOutcome run(CheckInput input) {
        List<Endpoint> wanted = new ArrayList<>();
        for (String text : input.list("endpoints")) {
            Routes.parse(text).ifPresent(wanted::add);
        }
        if (wanted.isEmpty()) {
            return CriterionOutcome.notApplicable("La rúbrica no lista ningún endpoint");
        }
        Scan scan;
        String tool;
        String version;
        try {
            if (language == ProgrammingLanguage.JAVA) {
                JavaProject project = JavaProject.of(input.files());
                if (project.isEmpty()) {
                    return CriterionOutcome.notApplicable("No hay archivos Java para analizar");
                }
                scan = JavaRoutes.read(project);
                tool = JavaProject.TOOL;
                version = JavaProject.version();
            } else {
                CSharpProject project = CSharpProject.of(input.files());
                if (project.isEmpty()) {
                    return CriterionOutcome.notApplicable("No hay archivos C# para analizar");
                }
                scan = CSharpRoutes.read(project);
                tool = CSharpProject.TOOL;
                version = CSharpProject.version();
            }
        } catch (StaticAnalysisUnavailableException unavailable) {
            return CriterionOutcome.pending(unavailable.getMessage(), null, null);
        }
        return score(wanted, scan, tool, version);
    }

    private CriterionOutcome score(List<Endpoint> wanted, Scan scan, String tool, String version) {
        List<Evidence> missing = new ArrayList<>();
        List<String> interpretation = new ArrayList<>();
        interpretation.add("Se leyeron las rutas del código de " + language.displayName() + " con " + tool + " "
                + version + "; el código no se ejecuta");
        int found = 0;
        for (Endpoint endpoint : wanted) {
            Optional<Route> where = scan.routes().stream().filter(route -> route.covers(endpoint)).findFirst();
            if (where.isPresent()) {
                found++;
                interpretation.add("Encontrado " + endpoint.text() + " en " + where.get().file() + ":"
                        + where.get().line());
            } else {
                missing.add(new Evidence(null, null, "missing_endpoint", "Falta el endpoint " + endpoint.text()));
            }
        }
        boolean partial = scan.unresolved() > 0;
        if (partial) {
            interpretation.add("Cobertura parcial: " + scan.unresolved() + " ruta(s) tienen un camino que no se "
                    + "pudo resolver (se calcula o viene de una variable), así que un endpoint faltante puede estar "
                    + "declarado ahí");
        }
        Map<String, String> measures = new LinkedHashMap<>();
        measures.put("requested", String.valueOf(wanted.size()));
        measures.put("found", String.valueOf(found));
        measures.put("routes_read", String.valueOf(scan.routes().size()));
        measures.put("routes_unresolved", String.valueOf(scan.unresolved()));
        interpretation.add("Puntaje: porcentaje de endpoints pedidos que se encontraron");
        BigDecimal score = HUNDRED.multiply(BigDecimal.valueOf(found))
                .divide(BigDecimal.valueOf(wanted.size()), SCALE, RoundingMode.HALF_UP);
        return CriterionOutcome.completed(score, partial ? Applicability.PARTIAL : Applicability.APPLICABLE, missing,
                interpretation, measures, tool, version);
    }
}
