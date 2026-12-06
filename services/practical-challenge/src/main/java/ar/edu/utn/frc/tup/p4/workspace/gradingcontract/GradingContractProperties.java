package ar.edu.utn.frc.tup.p4.workspace.gradingcontract;

import lombok.Data;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Configuration of the grading contract, bound from {@code app.grading-contract}. It starts in
 * {@link GradingContractMode#SHADOW}, like {@code app.template-validation.mode}: the contract reports what it finds
 * before it can reject a save, block a publication or keep a challenge out of the pool. A deployment whose content
 * already satisfies the contract, or that accepted it, turns it {@link GradingContractMode#ON}.
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.grading-contract")
@SuppressWarnings("PMD.CommentSize")
public class GradingContractProperties {

    /** Mode of the contract: {@code off}, {@code shadow} or {@code on}. */
    private GradingContractMode mode = GradingContractMode.SHADOW;
}
