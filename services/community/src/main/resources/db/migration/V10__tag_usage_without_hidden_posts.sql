-- V10: hidden posts stop counting in tags.usage_count (HU-C6.2-T15).
-- The trending tags are the tags ordered by usage_count. A post hidden by moderation kept counting,
-- so a hidden thread still pushed its tags up. The application now releases the usage when a post
-- is hidden and counts it again when it is restored; this brings existing rows in line, with the
-- same live definition: not soft deleted and not HIDDEN.

UPDATE tags t
SET usage_count = live.total
FROM (
    SELECT t2.id, count(p.id) AS total
    FROM tags t2
    LEFT JOIN post_tags pt ON pt.tag_id = t2.id
    LEFT JOIN posts p ON p.id = pt.post_id AND NOT p.is_deleted AND p.status <> 'HIDDEN'
    GROUP BY t2.id
) live
WHERE live.id = t.id AND t.usage_count <> live.total;
