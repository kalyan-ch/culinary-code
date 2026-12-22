-- What the guided flow was asked for (meals, diets, daily targets, recipe source, time limit), kept
-- with the plan so "Edit" can reopen the wizard prefilled. All null for plans made without it.
ALTER TABLE meal_plans
    ADD COLUMN plan_meal_types      TEXT,   -- comma-separated meal_type names
    ADD COLUMN plan_diets           TEXT,   -- comma-separated diet tag names
    ADD COLUMN daily_kcal_target    INTEGER CHECK (daily_kcal_target > 0),
    ADD COLUMN daily_protein_g      INTEGER CHECK (daily_protein_g > 0),
    ADD COLUMN daily_carbs_g        INTEGER CHECK (daily_carbs_g > 0),
    ADD COLUMN daily_fibre_g        INTEGER CHECK (daily_fibre_g > 0),
    ADD COLUMN daily_fat_g          INTEGER CHECK (daily_fat_g > 0),
    ADD COLUMN include_published    BOOLEAN,
    ADD COLUMN max_total_minutes    INTEGER CHECK (max_total_minutes > 0);
