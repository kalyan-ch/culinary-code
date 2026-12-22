-- Goal and goal weight belong to a plan ("lose 10 kg by spring"), not to the person, whose
-- stats stay on the profile. Each user's profile goal is copied onto their plans, then dropped.
ALTER TABLE meal_plans
    ADD COLUMN plan_goal      TEXT CHECK (plan_goal IN ('lose', 'maintain', 'gain')),
    ADD COLUMN goal_weight_kg NUMERIC(5,1) CHECK (goal_weight_kg BETWEEN 30 AND 300);

UPDATE meal_plans mp
SET plan_goal = np.goal
FROM nutrition_profiles np
WHERE np.user_id = mp.user_id;

ALTER TABLE nutrition_profiles DROP COLUMN goal;
