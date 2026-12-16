-- ----------------------------------------------------------------------------
-- FITNESS TRACKING (Weight-loss fitness app: Android build plan, Phase 1)
--
-- What was eaten, plus what the phone reads from Samsung Health (activity, workouts, weight),
-- so the daily calorie budget is computed here and any client shows the same numbers.
-- Health rows are upserted by a natural key, so the app can re-upload a day without duplicates.
-- ----------------------------------------------------------------------------

-- Nutrition is a snapshot taken when logged: editing the recipe later doesn't rewrite past days.
CREATE TABLE food_log_entries (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id         UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    eaten_on        DATE NOT NULL,
    meal_type       meal_type NOT NULL,
    recipe_id       UUID REFERENCES recipes(id) ON DELETE SET NULL,
    plan_entry_id   UUID REFERENCES meal_plan_entries(id) ON DELETE SET NULL,
    servings        NUMERIC(4,2) NOT NULL DEFAULT 1 CHECK (servings > 0),
    name            TEXT NOT NULL,
    kcal            NUMERIC(6,0) NOT NULL CHECK (kcal >= 0),
    protein_g       NUMERIC(6,1),
    carbs_g         NUMERIC(6,1),
    fat_g           NUMERIC(6,1),
    fibre_g         NUMERIC(6,1),
    complete        BOOLEAN NOT NULL DEFAULT true,   -- false: the recipe's nutrition was partial
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_food_log_entries_user_day ON food_log_entries(user_id, eaten_on);

-- One weigh-in per day; a later upload for the same day replaces it.
CREATE TABLE weight_logs (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id         UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    measured_on     DATE NOT NULL,
    weight_kg       NUMERIC(5,1) NOT NULL CHECK (weight_kg BETWEEN 30 AND 300),
    source          TEXT NOT NULL,
    UNIQUE (user_id, measured_on)
);

CREATE TABLE activity_days (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id         UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    day             DATE NOT NULL,
    steps           INTEGER NOT NULL CHECK (steps >= 0),
    active_kcal     INTEGER NOT NULL CHECK (active_kcal >= 0),
    total_kcal      INTEGER CHECK (total_kcal >= 0),
    source          TEXT NOT NULL,
    synced_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (user_id, day)
);

-- external_id is the Samsung Health or Health Connect record id.
CREATE TABLE workouts (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id         UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    external_id     TEXT NOT NULL,
    started_at      TIMESTAMPTZ NOT NULL,
    ended_at        TIMESTAMPTZ NOT NULL,
    type            TEXT NOT NULL,
    duration_min    INTEGER NOT NULL CHECK (duration_min >= 0),
    kcal            INTEGER CHECK (kcal >= 0),
    distance_m      INTEGER CHECK (distance_m >= 0),
    avg_heart_rate  INTEGER CHECK (avg_heart_rate > 0),
    source          TEXT NOT NULL,
    UNIQUE (user_id, external_id),
    CHECK (ended_at >= started_at)
);

CREATE INDEX idx_workouts_user_started ON workouts(user_id, started_at);

-- Share of the day's active calories added back to the budget (see the plan's budget section).
ALTER TABLE nutrition_profiles
    ADD COLUMN earn_back_factor NUMERIC(3,2) NOT NULL DEFAULT 0.5 CHECK (earn_back_factor BETWEEN 0 AND 1);
