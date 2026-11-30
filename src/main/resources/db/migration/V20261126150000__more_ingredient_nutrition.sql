-- ----------------------------------------------------------------------------
-- MORE INGREDIENT NUTRITION
--
-- Fills gaps that high-protein and Indian recipes hit: missing ingredients, other names for
-- catalogue items, and densities so cups/tbsp convert to grams. Hand-written, not generated
-- from review.csv. Values are per 100 g from USDA FoodData Central SR Legacy (fdc_id given);
-- densities come from USDA portion weights unless marked "estimate".
-- ----------------------------------------------------------------------------

-- Densities (g/ml) for catalogue rows that had none.
UPDATE ingredients SET grams_per_ml = d.grams_per_ml
FROM (VALUES ('ghee', 0.865),               -- 1 tbsp = 12.8 g
             ('lime', 1.04),                -- lime juice, 1 tbsp = 15.4 g
             ('greek yogurt', 0.96),        -- estimate: ~227 g per cup
             ('parmesan cheese', 0.423),    -- grated, 1 cup = 100 g
             ('desiccated coconut', 0.393), -- shredded, 1 cup = 93 g
             ('chickpeas', 0.693),          -- cooked, 1 cup = 164 g
             ('kidney beans', 0.748),       -- cooked, 1 cup = 177 g
             ('cashews', 0.579),            -- whole, 1 cup = 137 g
             ('chia seeds', 0.85),          -- estimate: ~12.5 g per tbsp
             ('dates', 0.621)               -- chopped, 1 cup = 147 g
     ) AS d(name, grams_per_ml)
WHERE ingredients.user_id IS NULL AND ingredients.name = d.name;

-- New ingredients.
INSERT INTO ingredients (name, category, default_unit, user_id, fdc_id, kcal, protein_g, carbs_g, fat_g,
                         sat_fat_g, fibre_g, sugars_g, sodium_mg, grams_per_ml, grams_per_piece)
VALUES ('cottage cheese', 'dairy',  'g',    NULL, 172179, 98,  11.12, 3.38,  4.3,   1.72, 0,    2.67, 315, 0.951, NULL),
       ('egg white',      'dairy',  'each', NULL, 172183, 52,  10.9,  0.73,  0.17,  0,    0,    0.71, 166, 1.027, 33),
       ('edamame',        'frozen', 'g',    NULL, 168410, 109, 11.22, 7.61,  4.73,  NULL, 4.8,  2.48, 6,   0.499, NULL),
       ('moong dal',      'pantry', 'g',    NULL, 174256, 347, 23.86, 62.62, 1.15,  0.35, 16.3, 6.6,  15,  0.875, NULL),
       ('atta',           'pantry', 'g',    NULL, 168893, 340, 13.21, 71.97, 2.5,   0.43, 10.7, 0.41, 2,   0.507, NULL),
       ('whey protein',   'pantry', 'g',    NULL, 173180, 352, 78.13, 6.25,  1.56,  0.78, 3.1,  0,    156, 0.41,  NULL),
       ('flaxseed',       'pantry', 'g',    NULL, 169414, 534, 18.29, 28.88, 42.16, 3.66, 27.3, 1.55, 30,  0.473, NULL), -- ground
       ('hemp seeds',     'pantry', 'g',    NULL, 170148, 553, 31.56, 8.67,  48.75, 4.6,  4,    1.5,  5,   0.676, NULL),
       ('chicken drumsticks', 'meat', 'each', NULL, 173614, 116, 19.41, 0,  3.71,  0.95, 0,    0,    114, NULL,  122), -- meat only; "1 drumstick without skin", like chicken thigh
       ('roti',           'bakery', 'each', NULL, 174075, 299, 7.85,  46.13, 9.2,   3.31, 9.7,  2.93, 298, NULL,  43),
       ('pav',            'bakery', 'each', NULL, 172793, 310, 10.86, 52.04, 6.47,  1.38, 2,    5.55, 467, NULL,  43), -- proxy: dinner roll
       ('soya chunks',    'pantry', 'g',    NULL, 172447, 328, 63.63, 25.41, 0.46,  0.05, 5.5,  20,   3,   0.25,  NULL), -- proxy: soy protein concentrate; density estimate
       ('poha',           'pantry', 'g',    NULL, 168877, 365, 7.13,  79.95, 0.66,  0.18, 1.3,  0.12, 5,   0.42,  NULL), -- proxy: raw white rice; density estimate
       ('kasuri methi',   'spice',  'tsp',  NULL, 170921, 279, 21.93, 52.1,  4.78,  0.12, 10.4, 7.27, 211, 0.122, NULL); -- dried fenugreek leaves; SR Legacy has only fenugreek seed, so proxy: dried coriander leaf

-- Other names, each copying the nutrition of the catalogue row it means.
INSERT INTO ingredients (name, category, default_unit, user_id, fdc_id, kcal, protein_g, carbs_g, fat_g,
                         sat_fat_g, fibre_g, sugars_g, sodium_mg, grams_per_ml, grams_per_piece)
SELECT alias.name, i.category, i.default_unit, NULL, i.fdc_id, i.kcal, i.protein_g, i.carbs_g, i.fat_g,
       i.sat_fat_g, i.fibre_g, i.sugars_g, i.sodium_mg, i.grams_per_ml, i.grams_per_piece
FROM (VALUES ('yogurt', 'natural yogurt'),
             ('curd', 'natural yogurt'),
             ('hung curd', 'greek yogurt'),
             ('heavy cream', 'double cream'),
             ('oil', 'vegetable oil'),
             ('cilantro', 'coriander'),
             ('kashmiri red chili powder', 'kashmiri chilli powder'),
             ('kashmiri chili powder', 'kashmiri chilli powder'),
             ('besan', 'chickpea flour'),
             ('gram flour', 'chickpea flour'),
             ('rajma', 'kidney beans'),
             ('masoor dal', 'red lentils'),
             ('hing', 'asafoetida'),
             ('chapati', 'roti'),
             ('meal maker', 'soya chunks'),
             ('protein powder', 'whey protein')) AS alias(name, source)
JOIN ingredients i ON i.user_id IS NULL AND i.name = alias.source;

INSERT INTO ingredients (name, category, default_unit, user_id, kcal, protein_g, carbs_g, fat_g,
                         sat_fat_g, fibre_g, sugars_g, sodium_mg, grams_per_ml)
VALUES ('water', 'pantry', 'ml', NULL, 0, 0, 0, 0, 0, 0, 0, 0, 1);

-- Recipes saved before these existed point at the user's own copy of the name. Curated wins
-- on save anyway, so move those lines to the curated row and drop the now-unused copies.
-- Imports can keep a note in the name ("Cilantro (to garnish)", "2% cottage cheese"); those
-- known cases are mapped by hand, and the note moves to the line's notes.
CREATE TEMP TABLE ingredient_alias ON COMMIT DROP AS
SELECT * FROM (VALUES ('cilantro (to garnish)', 'cilantro', 'to garnish'),
                      ('2% cottage cheese', 'cottage cheese', '2%')) AS a(own_name, curated_name, note);

UPDATE recipe_ingredients ri
SET notes = coalesce(nullif(ri.notes, ''), a.note)
FROM ingredients mine JOIN ingredient_alias a ON lower(mine.name) = a.own_name
WHERE ri.ingredient_id = mine.id AND mine.user_id IS NOT NULL;

CREATE TEMP TABLE ingredient_relink ON COMMIT DROP AS
SELECT mine.id AS old_id, curated.id AS new_id
FROM ingredients mine
LEFT JOIN ingredient_alias a ON a.own_name = lower(mine.name)
JOIN ingredients curated ON curated.user_id IS NULL AND curated.name = coalesce(a.curated_name, lower(mine.name))
WHERE mine.user_id IS NOT NULL;

UPDATE recipe_ingredients ri SET ingredient_id = r.new_id FROM ingredient_relink r WHERE ri.ingredient_id = r.old_id;
UPDATE grocery_list_items gi SET ingredient_id = r.new_id FROM ingredient_relink r WHERE gi.ingredient_id = r.old_id;
DELETE FROM ingredients WHERE id IN (SELECT old_id FROM ingredient_relink);
