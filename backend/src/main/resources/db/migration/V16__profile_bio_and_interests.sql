-- optional public bio; null when the member wrote none
ALTER TABLE app_user ADD COLUMN bio varchar(300) CHECK (length(trim(bio)) > 0);
-- event tag slugs the member picked; empty, or 5 to 8
ALTER TABLE app_user ADD COLUMN interests text[] NOT NULL DEFAULT '{}'
    CHECK (cardinality(interests) = 0 OR cardinality(interests) BETWEEN 5 AND 8);
