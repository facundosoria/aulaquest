package ar.edu.utn.frc.tup.p4.workspace.gradingcontract;

import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.ScoringSuites;

import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.Set;

/**
 * Answers the composition module which components the grading suites score, with the same reading of the
 * descriptor the contract enforces: the block the teacher wrote when it exists, and otherwise the only block the
 * data determine. A descriptor that cannot be read scores nothing, since the contract already reports it.
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class GradingSuites implements ScoringSuites {

    @Override
    public Set<String> scoredBy(String gradingYaml, EvaluationDocument evaluation) {
        if (gradingYaml == null || evaluation == null) {
            return Set.of();
        }
        Optional<GradingDescriptor> descriptor = GradingDescriptor.read(gradingYaml).descriptor();
        return descriptor.map(read -> SuiteComponentMapping.gradedComponents(read, evaluation)).orElse(Set.of());
    }
}
