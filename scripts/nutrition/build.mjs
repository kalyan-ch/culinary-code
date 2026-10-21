// One-off seed tooling for NUTRITION_PLAN.md. Never runs in the app.
//
//   node build.mjs review <usda-sr-legacy-dir> <reference-migration.sql>   > review.csv
//   node build.mjs migration review.csv                                      > V..__ingredient_nutrition.sql
//
// "review" joins matches.csv (hand-picked USDA description per curated ingredient) with the
// SR Legacy CSV export and flags rows a person should look at. "migration" turns the reviewed
// CSV into SQL as-is, so hand edits to review.csv are what ship.
import { readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const NUTRIENTS = { 1008: "kcal", 1003: "protein_g", 1005: "carbs_g", 1004: "fat_g", 1258: "sat_fat_g",
  1079: "fibre_g", 2000: "sugars_g", 1093: "sodium_mg" };
const COLUMNS = ["ingredient", "default_unit", "fdc_id", "usda_description", ...Object.values(NUTRIENTS),
  "grams_per_ml", "grams_per_piece", "portion_used", "flags", "atwater_override", "note"];
const ML = { cup: 236.6, tbsp: 14.79, tablespoon: 14.79, tsp: 4.93, teaspoon: 4.93, "fl oz": 29.57 };
const COUNT_UNITS = new Set(["each", "clove", "stalk", "sheet"]);
// Portion names tried in order for one "each"; medium first, per the plan's accuracy note.
const PIECE_PATTERNS = { each: [/\bmedium\b/, /^(fruit|whole|pepper|breast|thigh|wing|chop|link|sausage|egg|fillet)/,
  /^(slice|piece|item|large|small)/], clove: [/^cloves?\b/], stalk: [/^stalks?\b/], sheet: [/^sheets?\b/] };

/** Handles quoted fields with "" escapes; enough for USDA's export and our own files. */
function parseLine(line) {
  const fields = [];
  let field = "", quoted = false;
  for (let i = 0; i < line.length; i++) {
    const c = line[i];
    if (quoted) {
      if (c === '"' && line[i + 1] === '"') { field += '"'; i++; }
      else if (c === '"') quoted = false;
      else field += c;
    } else if (c === '"') quoted = true;
    else if (c === ",") { fields.push(field); field = ""; }
    else field += c;
  }
  return [...fields, field];
}

function readCsv(path) {
  const [header, ...rows] = readFileSync(path, "utf8").split(/\r?\n/).filter(Boolean).map(parseLine);
  return rows.map((row) => Object.fromEntries(header.map((name, i) => [name, row[i] ?? ""])));
}

const csvField = (value) => (/[",\n]/.test(String(value)) ? `"${String(value).replace(/"/g, '""')}"` : String(value ?? ""));
const round = (n, places) => (n == null ? "" : String(Number(n.toFixed(places))));

/** Fibre is ~2 kcal/g, not 4, so it's split out of carbs-by-difference to avoid flagging every spice. */
export function atwaterOk(row) {
  const [kcal, p, c, f, fibre] = ["kcal", "protein_g", "carbs_g", "fat_g", "fibre_g"].map((k) => Number(row[k] || 0));
  const estimate = 4 * p + 4 * (c - fibre) + 2 * fibre + 9 * f;
  return Math.abs(estimate - kcal) <= Math.max(0.15 * kcal, 10);
}

function review(usdaDir, referenceSql) {
  const defaultUnits = Object.fromEntries([...readFileSync(referenceSql, "utf8")
    .matchAll(/\('([^']+)','[a-z]+','([a-z]+)',NULL\)/g)].map((m) => [m[1], m[2]]));
  const fdcByDescription = Object.fromEntries(readCsv(join(usdaDir, "food.csv")).map((f) => [f.description, f.fdc_id]));

  const matches = readCsv(join(dirname(fileURLToPath(import.meta.url)), "matches.csv"));
  const wanted = new Set(matches.map((m) => fdcByDescription[m.usda_description]).filter(Boolean));
  const nutrients = {}, portions = {};
  for (const n of readCsv(join(usdaDir, "food_nutrient.csv"))) {
    if (wanted.has(n.fdc_id) && NUTRIENTS[n.nutrient_id]) (nutrients[n.fdc_id] ??= {})[NUTRIENTS[n.nutrient_id]] = Number(n.amount);
  }
  for (const p of readCsv(join(usdaDir, "food_portion.csv"))) {
    if (wanted.has(p.fdc_id)) (portions[p.fdc_id] ??= []).push(p);
  }

  const missing = Object.keys(defaultUnits).filter((name) => !matches.some((m) => m.ingredient === name));
  if (missing.length) throw new Error(`matches.csv has no row for: ${missing.join(", ")}`);

  const out = [COLUMNS.join(",")];
  for (const m of matches) {
    const unit = defaultUnits[m.ingredient];
    const fdcId = fdcByDescription[m.usda_description];
    const flags = [];
    if (m.usda_description && !fdcId) throw new Error(`No USDA food "${m.usda_description}" for ${m.ingredient}`);
    if (!fdcId) flags.push("no_match");
    if (m.note.startsWith("proxy")) flags.push("proxy");

    const own = portions[fdcId] ?? [];
    const volume = own.map((p) => ({ p, unit: p.modifier.match(/^(cup|tbsp|tablespoon|tsp|teaspoon|fl oz)\b/)?.[1] }))
      .filter((v) => v.unit)
      .sort((a, b) => (b.p.modifier === b.unit) - (a.p.modifier === a.unit))[0];
    const density = m.grams_per_ml ? Number(m.grams_per_ml)
      : volume && Number(volume.p.gram_weight) / (Number(volume.p.amount) * ML[volume.unit]);

    let piece = m.grams_per_piece ? Number(m.grams_per_piece) : null, portionUsed = m.grams_per_piece ? "manual" : "";
    if (COUNT_UNITS.has(unit) && piece == null) {
      const hit = (PIECE_PATTERNS[unit] ?? []).map((re) => own.find((p) => re.test(p.modifier))).find(Boolean);
      if (hit) { piece = Number(hit.gram_weight) / Number(hit.amount); portionUsed = hit.modifier; }
    }
    if (fdcId && COUNT_UNITS.has(unit) && piece == null) flags.push("no_piece_weight");
    if (fdcId && ["ml", "tsp", "tbsp"].includes(unit) && density == null) flags.push("no_density");

    const values = nutrients[fdcId] ?? {};
    const row = { ingredient: m.ingredient, default_unit: unit, fdc_id: fdcId ?? "", usda_description: m.usda_description,
      ...Object.fromEntries(Object.values(NUTRIENTS).map((k) => [k, round(values[k], k === "kcal" || k === "sodium_mg" ? 0 : 2)])),
      grams_per_ml: round(density, 3), grams_per_piece: COUNT_UNITS.has(unit) ? round(piece, 1) : "",
      portion_used: portionUsed, atwater_override: m.atwater_override, note: m.note };
    if (fdcId && !m.atwater_override && !atwaterOk(row)) flags.push("atwater");
    row.flags = flags.join(" ");
    out.push(COLUMNS.map((c) => csvField(row[c])).join(","));
  }
  return out.join("\n") + "\n";
}

function migration(reviewCsv) {
  const rows = readCsv(reviewCsv);
  const num = (v) => (v === "" ? "NULL" : String(Number(v)));
  const updates = rows.filter((r) => r.fdc_id).map((r) =>
    `UPDATE ingredients SET fdc_id = ${num(r.fdc_id)}, kcal = ${num(r.kcal)}, protein_g = ${num(r.protein_g)}, ` +
    `carbs_g = ${num(r.carbs_g)}, fat_g = ${num(r.fat_g)}, sat_fat_g = ${num(r.sat_fat_g)}, fibre_g = ${num(r.fibre_g)}, ` +
    `sugars_g = ${num(r.sugars_g)}, sodium_mg = ${num(r.sodium_mg)}, grams_per_ml = ${num(r.grams_per_ml)}, ` +
    `grams_per_piece = ${num(r.grams_per_piece)}\n    WHERE user_id IS NULL AND lower(name) = '${r.ingredient.replace(/'/g, "''")}';`);
  return `-- ----------------------------------------------------------------------------
-- INGREDIENT NUTRITION (NUTRITION_PLAN.md)
--
-- Per-100 g values from USDA FoodData Central SR Legacy (public domain), plus the density and
-- piece weight that turn "2 cups" or "1 onion" into grams. All nullable: invented ingredients
-- have none. GENERATED by scripts/nutrition/build.mjs from scripts/nutrition/review.csv;
-- edit the CSV and regenerate rather than editing this file.
-- ----------------------------------------------------------------------------

ALTER TABLE ingredients
    ADD COLUMN fdc_id          INTEGER,
    ADD COLUMN kcal            NUMERIC(8,2) CHECK (kcal >= 0),
    ADD COLUMN protein_g       NUMERIC(8,2) CHECK (protein_g >= 0),
    ADD COLUMN carbs_g         NUMERIC(8,2) CHECK (carbs_g >= 0),
    ADD COLUMN fat_g           NUMERIC(8,2) CHECK (fat_g >= 0),
    ADD COLUMN sat_fat_g       NUMERIC(8,2) CHECK (sat_fat_g >= 0),
    ADD COLUMN fibre_g         NUMERIC(8,2) CHECK (fibre_g >= 0),
    ADD COLUMN sugars_g        NUMERIC(8,2) CHECK (sugars_g >= 0),
    ADD COLUMN sodium_mg       NUMERIC(8,2) CHECK (sodium_mg >= 0),
    ADD COLUMN grams_per_ml    NUMERIC(6,3) CHECK (grams_per_ml > 0),
    ADD COLUMN grams_per_piece NUMERIC(8,2) CHECK (grams_per_piece > 0);

${updates.join("\n")}
`;
}

const [mode, ...args] = process.argv.slice(2);
if (mode === "review") process.stdout.write(review(...args));
else if (mode === "migration") process.stdout.write(migration(...args));
else if (mode) throw new Error(`Unknown mode ${mode}`);
