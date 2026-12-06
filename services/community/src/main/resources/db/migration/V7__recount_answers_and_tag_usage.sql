-- V7: recount the counters that deletions never decremented (issue 117).
-- Until this fix, deleting an answer left posts.answers_count untouched and deleting a post left
-- tags.usage_count untouched. The application now keeps both in step; this brings existing rows
-- back. V5 and V6 are taken by open pull requests (99 and 101); spring.flyway.out-of-order lets
-- them apply after this one.

UPDATE posts p
SET answers_count = live.total
FROM (
    SELECT p2.id, count(a.id) AS total
    FROM posts p2
    LEFT JOIN post_answers a ON a.post_id = p2.id AND NOT a.is_deleted
    GROUP BY p2.id
) live
WHERE live.id = p.id AND p.answers_count <> live.total;

UPDATE tags t
SET usage_count = live.total
FROM (
    SELECT t2.id, count(p.id) AS total
    FROM tags t2
    LEFT JOIN post_tags pt ON pt.tag_id = t2.id
    LEFT JOIN posts p ON p.id = pt.post_id AND NOT p.is_deleted
    GROUP BY t2.id
) live
WHERE live.id = t.id AND t.usage_count <> live.total;
