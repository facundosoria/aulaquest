-- Migration: V44__user_notification_search_text.sql
-- Description: Text column for the bell search bar. It holds title and body lowercased, without
-- accents and with whitespace collapsed, so a search for 'conservacion' finds 'Conservación'.
-- New rows get it from the application (NotificationSearchText); this migration backfills the
-- existing ones with an equivalent SQL expression that needs no extension.

ALTER TABLE user_notifications
    ADD COLUMN search_text VARCHAR(640);

UPDATE user_notifications
SET search_text = left(
        btrim(regexp_replace(
            translate(lower(title || ' ' || body),
                      'áàâäãåéèêëíìîïóòôöõúùûüñçý',
                      'aaaaaaeeeeiiiiooooouuuuncy'),
            '\s+', ' ', 'g')),
        640)
WHERE search_text IS NULL;
