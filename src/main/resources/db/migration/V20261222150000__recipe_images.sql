-- An imported recipe's image, downloaded once and served from our API (/api/v1/recipe/{id}/image)
-- so pages don't load images from the original site. One per recipe, gone with it.
CREATE TABLE recipe_images (
    recipe_id     UUID PRIMARY KEY REFERENCES recipes(id) ON DELETE CASCADE,
    content_type  TEXT NOT NULL,
    data          BYTEA NOT NULL,
    source_url    TEXT,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);
