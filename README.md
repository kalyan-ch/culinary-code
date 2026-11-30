# CulinaryCode

REST API for a personal cookbook: recipes, ingredients, tags, meal plans and accounts.
Frontend lives in [culinary-code-ui](../culinary-code-ui).

## Features

### Recipes
- Create, read, update and delete. Only the owner can edit or delete (403 for a published
  recipe you don't own).
- Fields: title (required), description, cuisine, servings (> 0), prep and cook time
  (minutes, ≥ 0), image URL, published flag.
- Total time is a Postgres generated column (prep + cook, blanks counted as 0).
- **Ingredients:** an ordered list. Each line has a name (required), a quantity (≥ 0), a unit
  and notes.
- **Steps:** an ordered list. Each step has an instruction (required) and an optional timer in
  minutes. Step numbers are assigned in order when they aren't given.
- **Tags:** any number, picked from the curated tags or invented on the spot.
- Saving a recipe replaces its ingredients, steps and tags in one transaction.
- Batch lookup of recipe summaries by a list of ids.

### Visibility
- Recipes are private by default; publishing one shares it.
- Anonymous visitors see published recipes only. Signed-in users see published recipes plus
  their own.
- Someone else's private recipe answers 404, not 403, so its existence isn't revealed.
- Every recipe response carries `owned`, so clients know whether to show edit controls.

### Search and listing
- `GET /recipe` is paginated (Spring `page`, `size`, `sort`).
- **Title:** case-insensitive substring. `%` and `_` are matched literally.
- **Cuisine:** exact match.
- **Tag:** case-insensitive match.
- **`mine=true`:** the caller's own recipes only. Anonymous callers get a 401.
- All filters combine.

### Ingredient catalogue
- 287 curated ingredients, each with an aisle category (produce, pantry, spice, dairy,
  meat, …) and a default unit.
- An ingredient name that isn't in the catalogue becomes an ingredient private to that user.
  It never enters the shared catalogue.
- Names are matched case-insensitively. Curated entries win over the user's own.
- `GET /ingredients` returns the catalogue plus the caller's own ingredients, sorted by name.

### Tags
- 47 curated tags, including meal types (breakfast, lunch, dinner, snack, brunch), courses
  (dessert, side, sauce, …), diets and cooking styles.
- Same rules as ingredients: unknown tags are private to the user, and curated tags win
  case-insensitively.

### Meal plans
- Named plans, from 1 to 31 days. A plan is visible only to its owner; anyone else gets a 404.
- **Entries** are a recipe, a date, a meal (breakfast, lunch, dinner or snack), servings and
  optional notes.
  - A slot can hold several entries.
  - Servings default to the recipe's own servings, or 1 if the recipe has none.
  - An entry's id stays the same when it is edited or moved.
- An entry can use any recipe the caller can see: their own or published ones.
- If a recipe is later made private, its entry stays in the plan marked "unavailable", with no
  title or id.
- An entry's date must fall within the plan. Shrinking a plan's dates so that entries would
  fall outside is a 409; nothing is deleted silently.
- Entries come back ordered by date, then meal (breakfast → snack), then creation time.
- The plan list is newest first and includes each plan's entry count.

#### Auto-fill
- `POST /meal-plans/{id}/fill` fills only empty slots. Existing entries are never touched.
- Recipes are matched to meals by their tags:
  - Breakfast, lunch and snack slots use recipes with that meal's tag. `brunch` counts for both
    breakfast and lunch.
  - Dinner slots use recipes tagged `dinner`, plus recipes with no meal or course tag.
  - Recipes tagged only `dessert`, `drink`, `sauce`, `side`, `appetizer` or `bread` are never
    picked.
- **Options:**
  - meal types (default: dinner only)
  - a date range inside the plan (defaults to the whole plan)
  - the caller's own recipes only, or published ones as well
  - tag
  - cuisine
  - maximum total time
- Picks are random. No recipe repeats within a plan, including recipes that were already in
  it.
- Slots fill in date order, then meal order. When the matching recipes run out, the remaining
  slots stay empty and are returned as `unfilled`.
- The whole fill is one transaction: it adds everything or nothing.

### Accounts and security
- **Email and password:**
  - Register (password at least 8 characters, email unique and case-insensitive), log in, log
    out, and `GET /me`.
  - Passwords are hashed with BCrypt.
  - Registering signs the new user in straight away.
- **Google sign-in (OAuth2):**
  - It links to an existing account only when Google reports the email as verified.
  - Otherwise it creates a new account with no password.
  - A Google-only account trying to log in with a password gets a clear 409 explaining that.
- **Sessions:** a `JSESSIONID` cookie (HttpOnly, SameSite=Lax, Secure in prod). SameSite=Lax
  stands in for CSRF tokens.
- **Errors:** every error is JSON `{"message"}`. Validation failures add
  `"errors": {field: message}`.
- **CORS:** allowed origins are set in `app.cors.allowed-origins`.

## Tech Stack

Java 25 · Spring Boot 4.1 (Web, Data JPA, Security, OAuth2 client) · PostgreSQL 16 · Flyway ·
Lombok · ModelMapper · springdoc-openapi (Swagger UI) · Gradle wrapper.

## API

All under `/api/v1`. Errors are `{"message"}`, plus `"errors": {field: message}` on validation
failures.

| Method | Path | Auth | Description |
|---|---|---|---|
| `POST` | `/auth/register` | — | Create account and sign in |
| `POST` | `/auth/login` | — | Sign in |
| `POST` | `/auth/logout` | ✓ | Sign out (204) |
| `GET` | `/auth/me` | ✓ | Current user |
| `GET` | `/recipe?q=&cuisine=&tag=&mine=&page=&size=` | — | Paginated, visible recipes |
| `GET` | `/recipe/{id}` | — | Recipe detail |
| `GET` | `/recipe/recipes?recipeIds=` | — | Summaries for a batch of ids |
| `POST` | `/recipe/create` | ✓ | Create recipe (201) |
| `PUT` | `/recipe/{id}` | ✓ owner | Replace recipe |
| `DELETE` | `/recipe/{id}` | ✓ owner | Delete recipe |
| `GET` | `/ingredients` | — | Curated catalogue + caller's own |
| `GET` | `/tags` | — | Curated tags + caller's own |
| `GET` | `/meal-plans` | ✓ | Caller's plans |
| `POST` | `/meal-plans` | ✓ | Create plan (201) |
| `GET` `PUT` `DELETE` | `/meal-plans/{id}` | ✓ owner | Read / update / delete plan (409 if shrinking orphans entries) |
| `POST` | `/meal-plans/{id}/entries` | ✓ owner | Add entry (201) |
| `PUT` `DELETE` | `/meal-plans/{id}/entries/{entryId}` | ✓ owner | Update / remove entry |
| `POST` | `/meal-plans/{id}/fill` | ✓ owner | Auto-fill empty slots |

Google sign-in starts at `/api/oauth2/authorization/google`. Swagger UI at `/swagger-ui.html` (local only, needs a signed-in session; disabled in prod).

## Running Locally

```
docker-compose up -d      # Postgres 16 on localhost:5432 (culinaryCode / developer / postgresDev)
./gradlew bootRun         # API on :8090, Flyway migrates on startup
```

Environment (all optional locally):

| Variable | Purpose |
|---|---|
| `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` | Google sign-in; redirect URI `{frontend-origin}/api/login/oauth2/code/google` |
| `PORT` | Server port (default 8090) |
| `COOKIE_SECURE` | `true` in prod (HTTPS) |

Deployment (Railway + Vercel): see [DEPLOYMENT.md](DEPLOYMENT.md).

## Running at home (macOS)

Serves the app to every device on the home network, like cheapify.

```sh
./deploy/install-macos.sh             # build API + UI, install launchd agents, start
./deploy/install-macos.sh uninstall   # stop and remove (keeps the database)
tail -f ~/Library/Logs/culinarycode.log
```

Re-run the install script after pulling changes in either repo. It expects the UI checkout at
`../culinary-code-ui` (override with `UI_DIR=...`).

- **Address:** `http://<LocalHostName>.local:3100`. Ports 3100/8091 leave dev (3000/8090) and
  cheapify (3000) free. Only the UI listens on the network; the API is bound to `127.0.0.1`.
- **Database:** the docker-compose Postgres, shared with dev. Set Docker Desktop to start at login.
- **Firewall:** allow incoming connections for `node` when macOS asks.
- **Sign-in:** use a password. Google rejects `.local` and private-IP redirect URIs, so Google
  sign-in only works on localhost and the hosted deployment.
- **Away from home:** use Tailscale, as with cheapify. Don't port-forward.

### Windows

```powershell
.\deploy\install-windows.ps1             # same, as scheduled tasks that start at logon
.\deploy\install-windows.ps1 uninstall
Get-Content -Wait $env:LOCALAPPDATA\culinarycode\api.log   # or ui.log
```

Same ports, database and sign-in rules as above. Needs Java, Node and Docker Desktop on `PATH`.
Run it once from an elevated PowerShell so it can open port 3100 on the Private network
profile. The address is `http://<computername>.local:3100`; if a device can't resolve it,
reserve the PC's IP in your router. If scripts are blocked, prefix the command with
`powershell -ExecutionPolicy Bypass -File`.

## Testing

`./gradlew test` — Mockito service tests, MockMvc controller tests, and repository tests on H2
(PostgreSQL mode). Postgres is not needed.
