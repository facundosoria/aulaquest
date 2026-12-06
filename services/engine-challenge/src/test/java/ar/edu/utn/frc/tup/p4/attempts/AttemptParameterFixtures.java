package ar.edu.utn.frc.tup.p4.attempts;

/** Complete persisted parameter data for attempt lifecycle fixtures. */
public final class AttemptParameterFixtures {

    private AttemptParameterFixtures() {
    }

    /** Returns a valid snapshot frozen from an effective cohort response.
     * @return serialized reward parameters
     */
    public static String rewardSnapshot() {
        return """
                {"xpByDifficulty":{"easy":100,"medium":250,"hard":500},
                 "personalizedXpByComplexity":{"low":10,"medium":20,"high":30},
                 "qualityVariationPercent":15,"aiBonusPenaltyPercent":20,
                 "versions":{"PAR-01":1,"PAR-02":1,"PAR-03":1,"PAR-04":1,"PAR-05":1,"PAR-13":1},
                 "coinsByRequirement":{"mandatory":100,"optional":50},
                 "maxRetries":3,"configurationRevision":0}
                """;
    }
}
