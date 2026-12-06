-- HU2/8: challenge-publish bodies include title, docente text and due date, so the
-- bell body column grows from 300 to 512. Docente, desafío and comisión are stored
-- so the row can be traced back to the publish without parsing the deep link.
ALTER TABLE user_notifications
    ALTER COLUMN body TYPE VARCHAR(512);

ALTER TABLE user_notifications
    ADD COLUMN docente_id UUID,
    ADD COLUMN desafio_id UUID,
    ADD COLUMN comision_id UUID;

CREATE INDEX idx_user_notifications_desafio ON user_notifications (desafio_id);
