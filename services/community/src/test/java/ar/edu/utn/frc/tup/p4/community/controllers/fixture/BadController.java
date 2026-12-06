package ar.edu.utn.frc.tup.p4.community.controllers.fixture;

import ar.edu.utn.frc.tup.p4.community.repositories.fixture.FixtureRepository;

/** Deliberate violation: a controller using a repository. */
public class BadController {

    private final FixtureRepository repository = new FixtureRepository();

    /** @return the (forbidden) repository */
    public FixtureRepository repository() {
        return repository;
    }
}
