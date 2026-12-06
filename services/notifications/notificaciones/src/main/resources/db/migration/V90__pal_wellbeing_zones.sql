-- Align wellbeing thermometer and hysteresis with the PAL zones:
-- 0-49 Triste, 50-79 Neutro, 80-100 Feliz.

UPDATE wellbeing_config
   SET base_sad_max = 49,
       base_happy_min = 80,
       hysteresis_up_to_neutral = 50,
       hysteresis_down_to_sad = 50,
       hysteresis_up_to_happy = 80,
       hysteresis_down_to_neutral = 80,
       updated_by = 'system',
       updated_at = TIMESTAMPTZ '2026-10-23T00:00:00Z'
 WHERE id = 1;
