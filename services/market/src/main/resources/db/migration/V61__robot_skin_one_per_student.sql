-- Migration V61: a student holds each paid robot skin once in the organization, whatever the course.
-- The offer row lock only serializes purchases inside one course, so this partial unique index settles the
-- race between two courses. An order holds the skin from its creation until it is cancelled, rejected or
-- expired (those leave the index) and keeps it when it is confirmed. A soft-deleted order does not hold it,
-- like the ownership query. robot_skin_template_id is filled only for ROBOT_SKIN orders.
ALTER TABLE orders ADD COLUMN robot_skin_template_id VARCHAR(50);

CREATE UNIQUE INDEX uk_orders_robot_skin_per_student
    ON orders (organization_id, student_id, robot_skin_template_id)
    WHERE robot_skin_template_id IS NOT NULL
      AND deleted = false
      AND status IN ('CREATED', 'HOLD_REQUESTED', 'HOLD_GRANTED', 'ITEM_PROVISION_REQUESTED',
                     'ITEM_PROVISIONED', 'CONFIRMED');
