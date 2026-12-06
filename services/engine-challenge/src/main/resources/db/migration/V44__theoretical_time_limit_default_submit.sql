-- G09-HU102: theoretical versions with a time limit and no explicit action
-- now submit at the time limit, including versions created before this change.
UPDATE challenge_version AS cv
   SET on_time_limit = 'SUBMIT'
  FROM challenge
 WHERE challenge.id = cv.challenge_id
   AND challenge.type = 'THEORETICAL'
   AND cv.time_limit_minutes IS NOT NULL
   AND cv.on_time_limit IS NULL;
