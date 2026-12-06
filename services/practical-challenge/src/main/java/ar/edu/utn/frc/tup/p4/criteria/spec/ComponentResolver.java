package ar.edu.utn.frc.tup.p4.criteria.spec;

import ar.edu.utn.frc.tup.p4.criteria.model.ComponentScope;

import java.util.List;
import java.util.Optional;

/**
 * Resolves the components of a challenge composition so a rubric can point a criterion at one of them. The
 * validator does not know challenges: whoever saves the rubric hands it what it knows about the challenge.
 */
@SuppressWarnings({"PMD.CommentSize"})
public interface ComponentResolver {

    /**
     * A resolver of a challenge without a composition: there are no components to point at.
     */
    ComponentResolver NONE = new ComponentResolver() {
        @Override
        public Optional<ComponentScope> resolve(String componentId) {
            return Optional.empty();
        }

        @Override
        public List<String> ids() {
            return List.of();
        }
    };

    /**
     * Finds a component.
     * @param componentId component id in the composition
     * @return the component with its root and language, or empty when the challenge has none
     */
    Optional<ComponentScope> resolve(String componentId);

    /**
     * The ids of the components of the challenge.
     * @return the ids, in composition order
     */
    List<String> ids();
}
