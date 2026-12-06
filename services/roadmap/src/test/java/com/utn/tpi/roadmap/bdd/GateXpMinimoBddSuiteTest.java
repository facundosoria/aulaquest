package com.utn.tpi.roadmap.bdd;

import io.cucumber.junit.platform.engine.Constants;
import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

/**
 * Suite del XP mínimo de la sección 4 (HT-20, escenario 2; T-58.1 y T-20.2): la
 * sección exige la 2 y 500 XP, y el gate y el avance la abren recién al llegar.
 */
@Suite
@IncludeEngines("cucumber")
@SelectClasspathResource("features/gate_ejemplo_profes_xp_minimo.feature")
@ConfigurationParameter(key = Constants.GLUE_PROPERTY_NAME, value = "com.utn.tpi.roadmap.bdd")
public class GateXpMinimoBddSuiteTest {
}
