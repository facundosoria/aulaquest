package ar.edu.utn.frc.tup.p4.community.shared.fixture;

import ar.edu.utn.frc.tup.p4.community.cohorts.fixture.FixtureFeature;

/** Deliberate violation: shared code depending on a feature package. */
public class BadShared {

    private final FixtureFeature feature = new FixtureFeature();

    /** @return the (forbidden) feature object */
    public FixtureFeature feature() {
        return feature;
    }
}
