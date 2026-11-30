-- Marks items the user added by hand, so rebuilding a list from its meal plan replaces only the
-- generated ones. Provenance rows can't tell them apart: they cascade away whenever a recipe is
-- edited, because its recipe_ingredients rows are replaced.
ALTER TABLE grocery_list_items ADD COLUMN added_manually BOOLEAN NOT NULL DEFAULT false;
