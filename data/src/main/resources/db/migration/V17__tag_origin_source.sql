-- SOURCE marks tags from the source's own classification; CATEGORY is only the copy of a Loc category.
ALTER TABLE catalog.event_tag DROP CONSTRAINT event_tag_origin_check;
ALTER TABLE catalog.event_tag ADD CONSTRAINT event_tag_origin_check
    CHECK (origin IN ('CATEGORY', 'SOURCE', 'GEMINI'));

-- Each writer replaces only its own origin, so the same tag can be stored once per origin.
ALTER TABLE catalog.event_tag DROP CONSTRAINT event_tag_pkey;
ALTER TABLE catalog.event_tag ADD PRIMARY KEY (event_id, tag, origin);

-- Import stored source tags as CATEGORY before. Category copies are exactly these slugs,
-- and no source mapping produces one of them, so every other CATEGORY row is a source tag.
UPDATE catalog.event_tag
SET origin = 'SOURCE'
WHERE origin = 'CATEGORY'
  AND tag NOT IN ('live-music', 'arts', 'sports', 'business', 'technology', 'learning', 'nature', 'other');

COMMENT ON TABLE catalog.event_tag IS
    'Closed discovery tags. CATEGORY copies the Loc category, SOURCE comes from the source classification, GEMINI comes from the description.';
