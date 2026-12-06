package ar.edu.utn.frc.tup.p4.community.posts.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * JPA entity mapped to the post_votes table.
 */
@Entity
@Table(name = "post_votes")
@IdClass(PostVoteId.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class PostVoteEntity {

    /** Target post identifier. */
    @Id
    @Column(name = "post_id", nullable = false)
    private UUID postId;

    /** Voting user identifier. */
    @Id
    @Column(name = "user_id", nullable = false)
    private UUID userId;

    /** Vote value: 1 for upvote, -1 for downvote. */
    @Column(name = "vote_value", nullable = false)
    private short voteValue;

    /** Creation timestamp. */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}
