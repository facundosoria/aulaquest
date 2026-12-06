-- Records which students a challenge pool variant has been drawn to, once per student (challenge-pools.md, 6.3).
-- The draw counts a student here inside the draw transaction, under the pool base lock, so two students that open
-- an attempt at the same time see each other's draw. A draw whose attempt never starts still counts.

CREATE TABLE challenge_pool_draws (
    variant_id         varchar(36) NOT NULL,
    motor_challenge_id varchar(255) NOT NULL,
    student_id         varchar(255) NOT NULL,
    drawn_at           timestamp(6) with time zone NOT NULL,
    PRIMARY KEY (variant_id, student_id),
    CONSTRAINT fk_challenge_pool_draws_variant FOREIGN KEY (variant_id)
        REFERENCES practical_challenges (practical_challenge_id)
);

CREATE INDEX ix_challenge_pool_draws_motor
    ON challenge_pool_draws (motor_challenge_id);
