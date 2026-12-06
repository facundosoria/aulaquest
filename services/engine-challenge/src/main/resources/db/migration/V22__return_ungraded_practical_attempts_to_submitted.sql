-- Remove the special review lifecycle while retaining the reason from Tema 05.
UPDATE attempt
SET status = 'SUBMITTED'
WHERE status = 'REVIEW_REQUIRED';
