package ar.edu.utn.frc.tup.p4.community.posts.entities;

import java.io.Serializable;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Composite primary key for answer_votes table.
 */
@Getter
@Setter
@EqualsAndHashCode
@NoArgsConstructor
@AllArgsConstructor
public class AnswerVoteId implements Serializable {

    /** Version UID for serialization. */
    private static final long serialVersionUID = 1L;

    /** Unique identifier of the answer. */
    private UUID answerId;

    /** Unique identifier of the voting user. */
    private UUID userId;
}
