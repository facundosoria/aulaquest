-- V8: index the attachment lookups by post (issue 119).
-- Every thread view (findByPostId) and every upload (countByPostId, 10 per post) filters
-- post_attachments by post_id, which had only its primary key. V5 to V7 are taken by open pull
-- requests (99, 101 and 117); spring.flyway.out-of-order lets them apply in any order.

CREATE INDEX idx_attachments_post ON post_attachments(post_id);
