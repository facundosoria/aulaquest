package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

/**
 * Limits of the agent edit analyzer.
 */
public class AgentEditAnalyzerConfigurationProperties {
    private int maxHunksPerProposal = 20;
    private int maxLinesPerHunk = 400;

    public int getMaxHunksPerProposal() {
        return maxHunksPerProposal;
    }

    public int getMaxLinesPerHunk() {
        return maxLinesPerHunk;
    }
}
