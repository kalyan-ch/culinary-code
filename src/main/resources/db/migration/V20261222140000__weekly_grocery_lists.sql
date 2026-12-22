-- Plans can now run for months, so a grocery list can cover just part of one (usually a week).
-- Both null: the whole plan, as every list made before this.
ALTER TABLE grocery_lists
    ADD COLUMN from_date DATE,
    ADD COLUMN to_date   DATE,
    ADD CONSTRAINT grocery_lists_range CHECK (to_date >= from_date);
