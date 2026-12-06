-- Configuracion de rachas por cohorte (issue #244): la meta diaria, la racha de
-- dias seguidos y la racha de desafios seguidos que paga el motor de desafios.
--
-- Courses solo la guarda y la entrega; el motor calcula las rachas. Una cohorte
-- sin fila responde los valores por defecto (todo apagado), asi que la fila
-- nace con el primer guardado del docente. Cada racha da un bono (XP y monedas)
-- y un boost de XP que sube cada boost_every_* hasta boost_max_percent.
--
-- Organizacion: la tabla no tiene organization_id propio. Es hija 1 a 1 de la
-- cohorte y solo se llega a ella por la cohorte, que se busca filtrada por la
-- organizacion de su course_base; asi la hereda (decision requireViaParent de
-- la skill tpi-adopt-organizations). Sin literales ni defaults de organizacion.
CREATE TABLE course_cohort_streak_settings (
    course_cohort_id UUID PRIMARY KEY REFERENCES course_cohort(id) ON DELETE CASCADE,
    timezone VARCHAR(64) NOT NULL,

    daily_goal_enabled BOOLEAN NOT NULL,
    daily_goal_target_challenges INTEGER NOT NULL CHECK (daily_goal_target_challenges > 0),
    daily_goal_bonus_xp INTEGER NOT NULL CHECK (daily_goal_bonus_xp >= 0),
    daily_goal_bonus_coins INTEGER NOT NULL CHECK (daily_goal_bonus_coins >= 0),

    daily_streak_enabled BOOLEAN NOT NULL,
    daily_streak_day_rule VARCHAR(16) NOT NULL
        CHECK (daily_streak_day_rule IN ('ANY_PASSED', 'DAILY_GOAL')),
    daily_streak_min_days INTEGER NOT NULL CHECK (daily_streak_min_days > 0),
    daily_streak_bonus_xp INTEGER NOT NULL CHECK (daily_streak_bonus_xp >= 0),
    daily_streak_bonus_coins INTEGER NOT NULL CHECK (daily_streak_bonus_coins >= 0),
    daily_streak_boost_every INTEGER NOT NULL CHECK (daily_streak_boost_every > 0),
    daily_streak_boost_step_percent INTEGER NOT NULL CHECK (daily_streak_boost_step_percent >= 0),
    daily_streak_boost_max_percent INTEGER NOT NULL CHECK (daily_streak_boost_max_percent >= 0),

    challenge_streak_enabled BOOLEAN NOT NULL,
    challenge_streak_min_challenges INTEGER NOT NULL CHECK (challenge_streak_min_challenges > 0),
    challenge_streak_bonus_xp INTEGER NOT NULL CHECK (challenge_streak_bonus_xp >= 0),
    challenge_streak_bonus_coins INTEGER NOT NULL CHECK (challenge_streak_bonus_coins >= 0),
    challenge_streak_boost_every INTEGER NOT NULL CHECK (challenge_streak_boost_every > 0),
    challenge_streak_boost_step_percent INTEGER NOT NULL CHECK (challenge_streak_boost_step_percent >= 0),
    challenge_streak_boost_max_percent INTEGER NOT NULL CHECK (challenge_streak_boost_max_percent >= 0),

    updated_by UUID,
    updated_at TIMESTAMP NOT NULL
);
