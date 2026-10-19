# Meal Planning — Combined Backend + UI Plan

Status: **planned, not started** (2026-10-17). Nothing below is built yet.

## Starting point
- Schema already exists in `V20260816220800__create_meal_plans_tables.sql`: `meal_plans` (owner,
  name, start/end date, `CHECK end_date >= start_date`) and `meal_plan_entries` (plan, recipe,
  planned date, `meal_type` enum, `servings_planned > 0`, notes). Both cascade on delete; the
  `updated_at` trigger covers `meal_plans`. **No migration is needed.**
- No entity, repository, service, controller or UI touches either table.
- The header nav and home page already link to `/meal-plan`, which currently 404s.
- `SecurityConfig` ends with `anyRequest().authenticated()`, so new `/api/v1/meal-plans/**`
  routes are closed to anonymous callers with no config change.
- Grocery lists (`grocery_list_item_sources.meal_plan_entry_id`) reference entries with
  `ON DELETE CASCADE`. That shapes the update strategy below.

## Decisions
1. **Entries get their own endpoints; no full replace.** This is a deliberate break from the
   recipe pattern, where saving deletes and recreates the child rows. If entries worked that
   way, every edit would give them new ids, and the cascade would wipe the grocery-list
   provenance built from them. An entry's id must stay the same for its whole life.
2. **Plans are never public.** Unlike recipes there is no published flag, so a plan the
   caller doesn't own is always a 404 and never a 403, because a 403 would reveal that the
   plan exists. Raise it as `ResponseStatusException(NOT_FOUND)`, which
   `GlobalExceptionHandler` already turns into the `{"message"}` body. No new exception class.
3. **An entry can point at any recipe the caller can see**: their own, or a published one,
   using the same visibility rule as `RecipeService.isVisibleTo`. A recipe they can't see is
   a 404 on add.
4. **What happens when a recipe later becomes invisible.** If its owner unpublishes it, the
   entry stays but the API returns it without the recipe's title or id, marked unavailable.
   It must not leak the private recipe. If the recipe is deleted, the DB cascade removes the
   entry. That is acceptable but silent; the UI won't explain it.
5. **`planned_date` must fall inside the plan's range.** The service checks this, because a
   DB `CHECK` can't compare against another table. Shrinking a plan's dates so that existing
   entries would fall outside is a **409** that tells the user to move or remove those
   entries first. Nothing is deleted without being asked.
6. **Cap a plan at 31 days**, checked at the API. Without a cap someone could create a plan
   spanning years, and the grid UI would have to render all of it.
7. **`servings_planned` defaults to the recipe's own servings** when the request leaves it
   out. The DB default of 1 is only the fallback for a recipe with no servings set.
8. **Overlapping plans are allowed.** Nothing needs them to be exclusive, and enforcing
   exclusivity would be extra code.
9. **Several entries per slot are allowed** (e.g. two dishes for dinner). There is no unique
   constraint and none gets added.
10. **Not designing for sync.** `LOCAL_FIRST_PLAN.md` is shelved. If it comes back, entries
    will need an `updated_at`, which they don't have. Add it then.

## Open questions (answer before or during build)
- **Recipe picker vs. title search.** Adding a recipe to a plan needs a picker. Without a
  title search the picker can only page through `/api/v1/recipe`, which won't scale past a
  few dozen recipes. **Recommendation:** build the `q` param on `GET /api/v1/recipe` first
  (the trigram index is already there; it's the smallest item on the task list), then use it
  in both `/search` and this picker.
- **Week-at-a-time vs. free range in the UI.** The schema allows any range. The plan below
  assumes the create form defaults to "this Monday to Sunday" but allows editing.

Resolved 2026-10-17: build title search first (done); new plans default to this Mon–Sun; picker
is a dedicated `RecipePicker` (F10 option b).

---

## API contract (both sides build against this; change it here first)

Base path `/api/v1/meal-plans`, every route authenticated (401 `{"message"}` otherwise).
Dates are ISO `YYYY-MM-DD` strings. `mealType` is one of `breakfast`, `lunch`, `dinner`, `snack`
(lower-case, matching the PG enum). Error bodies are the existing shape: 400
`{"message","errors":{field:msg}}`, 404/409 `{"message"}`.

| Method + path | Body | Success |
|---|---|---|
| `GET /` | — | 200 `MealPlanSummary[]`, newest `startDate` first, not paged |
| `POST /` | `MealPlanRequest` | 201 `MealPlanDetail`, `Location: /api/v1/meal-plans/{id}` |
| `GET /{id}` | — | 200 `MealPlanDetail` |
| `PUT /{id}` | `MealPlanRequest` | 200 `MealPlanDetail`; 409 if new range would orphan entries |
| `DELETE /{id}` | — | 204 |
| `POST /{id}/entries` | `MealPlanEntryCreateRequest` | 201 `MealPlanEntry` |
| `PUT /{id}/entries/{entryId}` | `MealPlanEntryUpdateRequest` | 200 `MealPlanEntry` |
| `DELETE /{id}/entries/{entryId}` | — | 204 |

Shapes:
- `MealPlanRequest`: `name` (non-blank), `startDate`, `endDate` (both required). Service
  rejects `endDate < startDate` and ranges over 31 days with 400 `{"message"}`.
- `MealPlanSummary`: `id`, `name`, `startDate`, `endDate`, `entryCount`.
- `MealPlanDetail`: `id`, `name`, `startDate`, `endDate`, `entries: MealPlanEntry[]`, ordered by
  `plannedDate`, then `mealType` (breakfast→snack), then creation time.
- `MealPlanEntry`: `id`, `plannedDate`, `mealType`, `servings`, `notes` (nullable), `recipeId`
  and `recipeTitle` (both null when unavailable), `available` (boolean).
- `MealPlanEntryCreateRequest`: `recipeId` (required), `plannedDate`, `mealType` (required),
  `servings` (optional, positive; null ⇒ recipe's servings, else 1), `notes` (optional).
- `MealPlanEntryUpdateRequest`: `plannedDate`, `mealType`, `servings` (all required, servings
  positive), `notes` (optional). Recipe can't be changed — remove and re-add.
- 404 for: plan not owned/missing, entry not in that plan, recipe not visible on add.
- 400 for `plannedDate` outside the plan's range.

---

## Backend (`culinary-code`)

### Tasks
1. **Entities.** Add `MealPlan` and `MealPlanEntry`, plus a `MealType` enum mapped the same way
   `Recipe.difficulty` maps `difficulty_level` (string enum with the named-enum JDBC type).
   An entry references its plan and its recipe as many-to-one. The plan holds its entries as
   a one-to-many ordered by date, then meal type, then creation time, so the API returns
   them in grid order without sorting.
2. **Repository.** `MealPlanRepository` needs a lookup by id and owner (returning empty when
   either doesn't match, which feeds decision 2), and a list of the owner's plans newest
   first. `MealPlanEntryRepository` is only needed if loading an entry through its plan's
   collection turns out awkward. Leave it out until it is.
3. **DTOs and requests.**
   - Summary for the list view: id, name, start, end, entry count.
   - Detail: summary fields plus entries.
   - Entry: id, date, meal type, servings, notes, recipe id, recipe title, available flag.
   - Plan request (create and update share one): name, start, end. Validate with bean
     validation (`@NotBlank` name, `@NotNull` dates). Check the range order and the 31-day
     cap in the service, since bean validation can't easily compare two fields.
   - Entry request: recipe id (create only), date, meal type, servings (`@Positive`,
     optional), notes.
4. **`MealPlanService`.** Plan CRUD and entry add/update/remove, each starting with the
   owned-plan lookup. Enforce decisions 3–7 here. Recipe visibility should reuse
   `RecipeService`'s rule rather than copy it. Make that rule package-visible or move it next
   to `RecipeSpecifications`, whichever is the smaller change.
5. **`MealPlanController`** at `/api/v1/meal-plans`:
   - `GET /` lists the caller's plans
   - `POST /` returns 201 with a Location header, matching recipe create
   - `GET /{id}`, `PUT /{id}`, `DELETE /{id}` (204)
   - `POST /{id}/entries` (201), `PUT /{id}/entries/{entryId}`,
     `DELETE /{id}/entries/{entryId}` (204)

   An entry id that belongs to a different plan is a 404, even if the caller owns both
   plans.
6. **Tests**, in the existing style (Mockito service tests, MockMvc controller tests, H2
   profile):
   - service: ownership 404s; date outside range; shrink-with-entries 409; 31-day cap;
     servings default; unpublished recipe hidden in the response
   - controller: anonymous 401; validation 400 shape; status codes per endpoint
   - `SecurityRulesTest`: one case confirming meal-plan routes reject anonymous callers

### Files touched
- New: `MealPlan`, `MealPlanEntry`, `MealType`, `MealPlanRepository`, `MealPlanService`,
  `MealPlanController`, DTO/request classes under a `model/mealplan` package, and tests.
- Maybe: `RecipeService` (expose the visibility rule).
- Unchanged: `SecurityConfig`, `GlobalExceptionHandler`, migrations.

---

## Frontend (`culinary-code-ui`)

### Patterns to follow (already in the codebase)
- **Pages read data as server components, and interactive pieces are small client
  components.** Same split as `recipe/[id]/page.tsx` (server) and `DeleteRecipeButton`
  (client).
- **After a change, call `router.refresh()`** so the server component re-fetches. No
  client-side copy of plan state and no optimistic updates. A round trip per action is
  fine at this scale.
- **Errors use `ApiError`.** Field errors go under their inputs from `err.errors`, as in
  `CreateRecipeForm`; other failures show `err.message` inline. A 404 from the API calls
  `notFound()`, as the recipe detail page does.
- **Styling uses the existing classes in `globals.css`** (`card`, `field-label`,
  `primaryButton`, `secondaryButton`, `ghostButton`, `dangerButton`, `chip`). No new design
  system and no new dependencies.

### Tasks

**F1. API layer**
- `lib/api/mealPlans.ts` in the same shape as `recipes.ts`, one function per endpoint: list,
  get, create, update, delete plan; add, update, remove entry.
- Add the matching types to `lib/api/types.ts`. Add a `MEAL_TYPES` constant (in display
  order: breakfast, lunch, dinner, snack) so the grid and forms share one list.

**F2. Route gating**
- Add `/meal-plan/:path*` to the `middleware.ts` matcher. Every page also calls
  `requireUser()` first, because the middleware only checks that a cookie exists.

**F3. `/meal-plan`: plan list page** (`app/meal-plan/page.tsx`, server)
- Shows the caller's plans newest first as `card`s: name, date range ("Oct 13 – Oct 19"),
  entry count, and a link to the plan.
- Empty state: a short line plus the create form, never a blank page.
- If the backend's sort order alone makes the current plan hard to find, highlight the plan
  covering today.

**F4. `NewMealPlanForm`** (client component, shown on the list page)
- Fields: name, start, end, using native `<input type="date">` (no date-picker library).
- Defaults: this Monday to Sunday, and name "Week of {Mon date}".
- Client-side check for end ≥ start, to avoid a wasted round trip. The API stays the real
  check, including the 31-day cap.
- On success, `router.push` to the new plan.

**F5. `/meal-plan/[id]`: plan page** (`app/meal-plan/[id]/page.tsx`, server)
- Header: plan name, date range, and the edit/delete controls (F7).
- Body: the grid (F6).
- 404 calls `notFound()`. Add `app/meal-plan/not-found.tsx` if the recipe one doesn't fit.

**F6. `MealPlanGrid`** (server component: layout only, with client components inside)
- On `sm` and wider: a table with one column per day and one row per meal type. Column
  headers show weekday + date, and today's column is highlighted.
- Below `sm`: a stacked list, one section per day with its meal types listed under it.
  Render both and toggle with Tailwind `hidden sm:block` and `sm:hidden`; no JS for this.
- For plans longer than 7 days, render one table per week. A wide table can't scroll
  sideways on a phone, and that rule applies at desktop widths too.
- Each cell lists its entries (F8) and ends with an "Add" button (F9).

**F7. `MealPlanSettings`** (client component, in the plan header)
- "Edit" opens an inline form (name, start, end) that saves via PUT. If the API answers 409
  because the new dates would drop entries, show its message inline and don't close the
  form.
- "Delete plan" uses `window.confirm` then DELETE, then `router.push("/meal-plan")`, like
  `DeleteRecipeButton`.

**F8. `MealPlanEntryItem`** (client component)
- Shows the recipe title as a link to `/recipe/{id}`, servings, and notes (truncated, full
  text on hover/title).
- Actions: edit servings/notes inline (PUT), move to another day/meal via two `<select>`s in
  the same edit form (PUT), and remove (DELETE, no confirm since it's cheap to re-add).
- An unavailable entry shows "Recipe no longer available" in muted text, with remove as the
  only action.

**F9. `AddEntryDialog`** (client component)
- Opened from a cell's "Add" button, with day and meal pre-filled from that cell.
- Fields: recipe (picker, F10), servings (optional; the placeholder says it defaults to the
  recipe's servings), notes.
- Use the native `<dialog>` element for focus trapping and Esc-to-close for free; no modal
  library.
- On success, close and `router.refresh()`.

**F10. Recipe picker**
- `Combobox` only deals in strings, but an entry needs a recipe **id**, and titles are not
  unique. Options:
  - (a) Add an optional `getKey`/object-options mode to `Combobox`.
  - (b) A small dedicated `RecipePicker` that debounces `listRecipes({ q })` and renders
    its own list of results.
  **Recommendation: (b)**, because `Combobox` filters a list it already holds, while this
  picker has to query the server as the user types. Changing `Combobox` would mean
  restructuring it.
- Results come from `GET /api/v1/recipe?q=` (the title-search prerequisite), showing
  everything the user can see. Show the title, plus cuisine to tell same-named recipes
  apart, and mark the user's own recipes.
- Shows clear states for "no matches" and "type to search".

**F11. "Add to meal plan" on the recipe detail page** (optional; can come later)
- On `/recipe/[id]`, when signed in, a button that picks a plan, a day and a meal. This is
  often more natural than starting from the grid. Skip it if time is short; the grid alone
  covers the feature.

**F12. Nav and home**
- Nothing to add; the Meal Plan link and home card already point at `/meal-plan`.
- The Grocery List link (`/meal-plan/grocery-list`) stays dead until the next phase. Hiding
  it is covered by the task list's dead-links item, not this plan.

**F13. Accessibility**
- Table: `<th scope>` on day and meal headers.
- Every icon-only button gets an `aria-label` ("Remove Pasta from Tue dinner").
- Errors are announced with `role="alert"`.
- The dialog returns focus to its "Add" button on close.

### Verification
- `tsc --noEmit` and `next build` clean. The build's intermittent ENOENT is a known issue;
  re-run on that failure.
- Click through in a browser: create a plan, add, edit and remove entries, rename, shrink
  dates (expect the 409 message), delete the plan, and check the phone-width layout. Record
  in this file what was and wasn't verified, as `RECIPE_CRUD_PLAN.md` does.

---

## Out of scope (this phase)
- Grocery list generation. It is the next phase and depends on decision 1 holding.
- Copying or duplicating a previous week, templates, drag-and-drop between cells.
- Nutrition totals, calendar export, sharing plans with other users.

## Build order
1. ✅ Title search on `GET /api/v1/recipe?q=` (case-insensitive substring; `/search` has a box).
2. ✅ Entities and repository; H2 generates the schema. **Not yet verified:** booting against
   Postgres (`ddl-auto: validate` catches any entity/column mismatch, e.g. the enum mapping).
3. ✅ Service and controller with tests (`./gradlew test` 143/143).
4. ⏳ Frontend F1–F4: API layer, gating, list page, create form.
5. ⏳ Frontend F5–F8: plan page, grid, settings, entry items.
6. ⏳ Frontend F9–F10, F13: add dialog, recipe picker, accessibility pass.
7. ⏳ (Optional) F11 "Add to meal plan" on the recipe page.
8. ⏳ Browser pass; update this file's status and `task-list`.

## Backend implementation notes (steps 2–3)
- **Meal-type ordering is done in Java, not `@OrderBy`.** H2 sorts the enum column
  alphabetically (dinner before lunch), unlike Postgres. `MealPlan.entries` is
  `@OrderBy("plannedDate, createdAt")`, and `MealPlanService` stable-sorts by date then `MealType`
  ordinal. `MealPlanRepositoryTest` proves breakfast<lunch<dinner<snack on H2.
- **Visibility rule shared** by making `RecipeService.isVisibleTo` package-private static.
- DTOs are records in one file, `model/mealplan/MealPlanDTOs.java` (same pattern as `AuthDTOs`).
  The entry response record is `MealPlanEntryDTO`, so it doesn't clash with the `MealPlanEntry`
  entity. The JSON shape matches the contract.
- 31-day cap counts days inclusively: start..start+30 is fine, start+31 is a 400.
- An invalid `mealType` (e.g. `"DINNER"`) is a 400 `"Malformed request body"`, not a field error,
  because Jackson rejects it before validation runs.
- No `MealPlanEntryRepository`: entries are reached through the plan's collection, and new ones
  get their ids from cascade-persist plus a flush.
- `GET /` reads `entryCount` by lazy-loading each plan's entries (N+1). That's fine at this scale;
  there's a `ponytail:` note on it.
- Entries added in the same Postgres transaction share `created_at` (`now()` is per-transaction),
  so the creation-time tiebreak only separates entries added by separate requests.
