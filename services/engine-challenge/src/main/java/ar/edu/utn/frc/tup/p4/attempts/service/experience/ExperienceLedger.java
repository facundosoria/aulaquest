package ar.edu.utn.frc.tup.p4.attempts.service.experience;

import ar.edu.utn.frc.tup.p4.attempts.model.ExperienceBreakdown;
import ar.edu.utn.frc.tup.p4.attempts.model.ReservedItemSnapshot;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.ExperienceAward;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.ModifierDetails;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.Xp;
import java.util.ArrayList;
import java.util.List;

/** Accumulates one award rows and step modifiers; the total is their sum. */
final class ExperienceLedger {

    /** Rows that explain the proportional amount. */
    private final List<ExperienceBreakdown.Row> rows;
    /** Modifiers of the steps applied after the rows. */
    private final List<ExperienceBreakdown.Modifier> modifiers;
    /** Awarded total, moved only by the recorded rows and deltas. */
    private int total;

    /** Starts a ledger at an existing amount.
     * @param start amount the ledger starts from
     */
    ExperienceLedger(Xp start) {
        this(start, List.of(), List.of());
    }

    private ExperienceLedger(Xp start, List<ExperienceBreakdown.Row> startRows,
            List<ExperienceBreakdown.Modifier> startModifiers) {
        total = start.points();
        rows = new ArrayList<>(startRows);
        modifiers = new ArrayList<>(startModifiers);
    }

    /** Continues a frozen award, so a later step explains only its own change.
     * @param award award to continue
     * @return ledger seeded with the award rows and modifiers
     */
    static ExperienceLedger continuing(ExperienceAward award) {
        ExperienceBreakdown breakdown = award.breakdown();
        List<ExperienceBreakdown.Row> startRows = breakdown.rows() == null ? List.of() : breakdown.rows();
        List<ExperienceBreakdown.Modifier> startModifiers =
                breakdown.modifiers() == null ? List.of() : breakdown.modifiers();
        return new ExperienceLedger(award.experience(), startRows, startModifiers);
    }

    /** Records the proportional step: the rows and the amount they explain.
     * @param rowsTotal amount split across the rows
     * @param splitRows rows that explain the amount
     */
    void addRows(Xp rowsTotal, List<ExperienceBreakdown.Row> splitRows) {
        rows.addAll(splitRows);
        total += rowsTotal.points();
    }

    /** Records one rule step as its modifier and moves the total by that delta.
     * @param type modifier type published in the breakdown
     * @param delta experience the step added, negative when it removed
     * @param details extra fields the step publishes with the modifier
     */
    void add(String type, Xp delta, ModifierDetails details) {
        ReservedItemSnapshot item = details.item();
        ModifierDetails.PenaltyShare penalty = details.penalty();
        modifiers.add(new ExperienceBreakdown.Modifier(type, details.aiUsageScore(),
                item == null ? null : item.effect(), item == null ? null : item.multiplier(),
                delta.points(), details.streakLength(), details.bonusCoins(), details.boostPercent(),
                penalty == null ? null : penalty.occurrences(), penalty == null ? null : penalty.percent(),
                penalty == null ? null : penalty.capped()));
        total += delta.points();
    }

    /** Freezes the recorded rows and modifiers into the award they explain.
     * @return the award whose total is the sum of the recorded steps
     */
    ExperienceAward award() {
        ExperienceBreakdown breakdown = new ExperienceBreakdown(total, null, List.copyOf(rows),
                List.copyOf(modifiers));
        return new ExperienceAward(Xp.of(total), breakdown);
    }
}
