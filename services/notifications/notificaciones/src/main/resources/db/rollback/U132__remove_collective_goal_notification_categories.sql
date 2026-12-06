-- Rollback for V132__add_collective_goal_notification_categories.sql

DELETE FROM notification_type_category
WHERE notification_type IN (
    'COLLECTIVE_GOAL_PUBLISHED',
    'COLLECTIVE_GOAL_CLOSING_SOON',
    'COLLECTIVE_GOAL_FUNDED',
    'COLLECTIVE_GOAL_FAILED',
    'COLLECTIVE_GOAL_CANCELLED'
);
