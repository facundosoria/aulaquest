package ar.edu.utn.frc.tup.p4.sokoban.domain;

import java.util.List;

/**
 * A gate as authored by a professor.
 * @param cell where the gate is placed
 * @param topic short subject shown to the student, for example "Collections (Map)"
 * @param description the statement of the snippet the student must write
 * @param checks the patterns that must all be present in the snippet
 */
public record GateDefinition(Cell cell, String topic, String description, List<GateCheck> checks) {
}
