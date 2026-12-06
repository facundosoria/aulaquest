-- G09-HU47: a challenge copied from the catalog could be published before this rule
-- existed, so its publication survived the V52 backfill. Such an origin can never be
-- offered again (requireShareable refuses a new publish), so the catalog must stop
-- listing and copying it: withdraw the publication and its exposure here.
-- A copy accepted before this withdrawal keeps completing (G09-HU47 race note).
UPDATE challenge
   SET sharing_id = NULL,
       shared_at = NULL,
       shared_version_id = NULL,
       shared_content_id = NULL,
       shared_content_revision = NULL,
       catalog_visibility = NULL
 WHERE source_challenge_id IS NOT NULL
   AND sharing_id IS NOT NULL;
