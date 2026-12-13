CREATE EXTENSION IF NOT EXISTS unaccent;
CREATE EXTENSION IF NOT EXISTS pg_trgm;

ALTER TABLE profile.profile ADD COLUMN handle VARCHAR(30);

UPDATE profile.profile p
SET handle = a.handle
FROM identity.account a
WHERE a.id = p.account_id;

ALTER TABLE profile.profile ALTER COLUMN handle SET NOT NULL;
ALTER TABLE profile.profile ADD CONSTRAINT uq_profile_handle UNIQUE (handle);

CREATE FUNCTION profile.normalize_search(text) RETURNS text
    LANGUAGE sql IMMUTABLE STRICT PARALLEL SAFE
    RETURN lower(public.unaccent('public.unaccent'::regdictionary, normalize($1, NFC)));

CREATE INDEX idx_profile_handle_trgm
    ON profile.profile USING gin (profile.normalize_search(handle) public.gin_trgm_ops);
CREATE INDEX idx_profile_display_name_trgm
    ON profile.profile USING gin (profile.normalize_search(display_name) public.gin_trgm_ops);
CREATE INDEX idx_profile_recent ON profile.profile (created_at DESC, account_id DESC);
