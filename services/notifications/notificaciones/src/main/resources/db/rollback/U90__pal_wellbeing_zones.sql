-- Restore the previous wellbeing thresholds (39/70 with hysteresis 42/37/72/65).

UPDATE wellbeing_config
   SET base_sad_max = 39,
       base_happy_min = 70,
       hysteresis_up_to_neutral = 42,
       hysteresis_down_to_sad = 37,
       hysteresis_up_to_happy = 72,
       hysteresis_down_to_neutral = 65,
       updated_by = 'system',
       updated_at = TIMESTAMPTZ '2026-10-17T00:00:00Z'
 WHERE id = 1;
