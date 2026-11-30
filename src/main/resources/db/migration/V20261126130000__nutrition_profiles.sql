-- ----------------------------------------------------------------------------
-- NUTRITION PROFILE (PLAN_WIZARD_PLAN.md)
--
-- What the guided meal-plan flow asks about the user, kept so the next plan starts prefilled.
-- One row per user; deleted with the account, or on its own via "Forget my details".
-- Enums are TEXT with CHECKs rather than Postgres types: they change with the UI, not the schema.
-- ----------------------------------------------------------------------------
CREATE TABLE nutrition_profiles (
    user_id     UUID PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    sex         TEXT NOT NULL CHECK (sex IN ('male', 'female')),
    age         INTEGER NOT NULL CHECK (age BETWEEN 13 AND 100),
    height_cm   NUMERIC(5,1) NOT NULL CHECK (height_cm BETWEEN 100 AND 250),
    weight_kg   NUMERIC(5,1) NOT NULL CHECK (weight_kg BETWEEN 30 AND 300),
    activity    TEXT NOT NULL CHECK (activity IN ('sedentary', 'light', 'moderate', 'active', 'very_active')),
    goal        TEXT NOT NULL CHECK (goal IN ('lose', 'maintain', 'gain')),
    diets       TEXT NOT NULL DEFAULT '',   -- comma-separated diet tag names
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TRIGGER trg_nutrition_profiles_updated_at
    BEFORE UPDATE ON nutrition_profiles
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();
