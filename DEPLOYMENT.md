# Deployment — Railway (API + Postgres) and Vercel (UI)

## The ordering problem, first

The three pieces reference each other's URLs, so nothing can be fully configured until
everything exists:

- the API needs the UI's URL (`FRONTEND_URL`, `CORS_ALLOWED_ORIGINS`)
- the UI needs the API's URL (`API_ORIGIN`)
- Google needs the UI's URL (redirect URI)

So deploy both first, let them fail, collect the two generated domains, then set the
variables and redeploy. Trying to get it right in one pass is what makes this frustrating.

Both platforms should build `main`, which is the default and now carries the auth work.

---

## 1. Railway — Postgres

New project → **Add service** → **Database** → **PostgreSQL**. Nothing to configure; note the
service name (it defaults to `Postgres`) because the API references it.

## 2. Railway — the API

**Add service** → **GitHub repo** → `kalyan-ch/culinary-code` (branch `main`).
Railway finds the `Dockerfile` and uses it; no buildpack settings needed.

**Settings → Networking → Generate Domain.** That gives the API a public URL. It is needed
below, and the service will not be reachable without it.

### Variables

Railway's Postgres publishes a `DATABASE_URL` in `postgresql://user:pass@host:port/db` form.
**That cannot be turned into a JDBC URL by prefixing `jdbc:`.** JDBC URLs do not carry
credentials — the `user:password@host` authority is a libpq convention the PostgreSQL JDBC
driver does not implement, so it reads the whole `postgres:PASSWORD@postgres.railway.internal`
as a hostname and fails with:

```
java.net.UnknownHostException: postgres:PASSWORD@postgres.railway.internal
```

Build the URL from the parts instead and pass the credentials separately, using Railway's
reference syntax (paste the `${{ }}` literally — Railway resolves them):

| Variable | Value |
|---|---|
| `SPRING_PROFILES_ACTIVE` | `prod` |
| `DB_URL` | `jdbc:postgresql://${{Postgres.PGHOST}}:${{Postgres.PGPORT}}/${{Postgres.PGDATABASE}}` |
| `DB_USERNAME` | `${{Postgres.PGUSER}}` |
| `DB_PASSWORD` | `${{Postgres.PGPASSWORD}}` |
| `FRONTEND_URL` | `https://<your-app>.vercel.app` — after step 3 |
| `CORS_ALLOWED_ORIGINS` | same as `FRONTEND_URL` |
| `COOKIE_SECURE` | `true` |
| `GOOGLE_CLIENT_ID` | from the Google console, **no quotes, no trailing space** |
| `GOOGLE_CLIENT_SECRET` | likewise |
| `OAUTH_REDIRECT_URI` | `https://<your-app>.vercel.app/api/login/oauth2/code/google` |

`SPRING_PROFILES_ACTIVE=prod` is not optional: `application.yml` hardcodes `active: local`,
and the local profile points at `localhost:5432`, so without it the service starts and fails
to reach a database.

`PORT` is injected by Railway and already read as `${PORT:8090}`. Don't set it.

### Private networking is IPv6-only, but do not force IPv6

`postgres.railway.internal` publishes AAAA records only. That is fine on its own — Java uses
IPv6 when there is no A record to prefer — so **no JVM flag is needed**.

Do **not** set `-Djava.net.preferIPv6Addresses=true`. It looks like the fix for an
`UnknownHostException` on the private hostname, but that error almost always means the
services are in different Railway projects (see below), and the flag then breaks all outbound
calls to the public internet: Railway's egress is IPv4-only, so anything with both A and AAAA
records — `www.googleapis.com`, for instance — is attempted over IPv6 and fails with

```
I/O error on POST "https://www.googleapis.com/oauth2/v4/token": Network is unreachable
```

which breaks Google sign-in at the token exchange while leaving the database working. If you
ever genuinely need to influence ordering, `-Djava.net.preferIPv6Addresses=system` respects
the OS preference per destination instead of forcing IPv6 everywhere.

The alternative to private networking is the public TCP proxy, which is IPv4 and needs no
flag — but the traffic leaves Railway's network and back, costing latency and egress:

```
DB_URL = jdbc:postgresql://${{Postgres.RAILWAY_TCP_PROXY_DOMAIN}}:${{Postgres.RAILWAY_TCP_PROXY_PORT}}/${{Postgres.PGDATABASE}}
```

Two other reasons the private hostname may never resolve: the services are in different
projects or environments (it is scoped to one project and environment), or the private
network had not finished initialising when the app booted — that one fixes itself on a plain
redeploy, which is how you tell it apart from a config problem.

### What happens on first boot

Flyway applies the whole migration chain against the empty database, which includes the
reference-data migration — 47 curated tags and 288 curated ingredients. That is intended in
production: an empty ingredient catalogue makes grocery-list merging and aisle grouping
useless. The local-only sample data is gone and does not run anywhere.

---

## 3. Vercel — the UI

Import `kalyan-ch/culinary-code-ui` (branch `main`). Next.js is detected
automatically; leave the build settings alone.

| Variable | Value |
|---|---|
| `API_ORIGIN` | `https://<your-api>.up.railway.app` |

Use the API's **public** domain (Settings → Networking → Public Networking, generating one if
it does not exist). Not `*.railway.internal` — that is the private network, unreachable from
Vercel, and pointing at it fails every proxied request with Vercel's
`404 DNS_HOSTNAME_RESOLVED_PRIVATE`. The two are opposites: `railway.internal` is how the API
reaches Postgres from inside Railway; `up.railway.app` is how Vercel reaches the API from
outside.

One variable, and it is easy to miss because it is **not** prefixed `NEXT_PUBLIC_`. That is
deliberate — the backend origin never reaches the browser. It is read in two places, both
server-side: `next.config.ts` (baked into the rewrite at build time) and `client.ts` (used at
runtime for server-side fetches). Because the rewrite is baked in at build time, **changing
this variable requires a redeploy, not just a restart.**

`.env.local` is gitignored, so nothing about this travelled with the commits.

---

## 4. Close the loop

1. Copy the Vercel domain into Railway's `FRONTEND_URL`, `CORS_ALLOWED_ORIGINS` and
   `OAUTH_REDIRECT_URI`.
2. Copy the Railway domain into Vercel's `API_ORIGIN`.
3. Redeploy both.

## 5. Google

In the Google console, add a second authorized redirect URI alongside the localhost one:

```
https://<your-app>.vercel.app/api/login/oauth2/code/google
```

It points at the **frontend**, not Railway. The callback is what sets the session cookie, so
it has to land on the origin the app is served from; a cookie set on the Railway origin is
third-party to the app and Safari discards it. This is also why `/api/*` is proxied through
Next at all.

Add it rather than replacing the localhost entry, or local development stops working. The
value must match Railway's `OAUTH_REDIRECT_URI` character for character; Google compares the
two literally. Changes can take a few minutes to propagate, so a `redirect_uri_mismatch`
straight after saving is worth retrying before you go looking for a typo.

**Google sign-in works only on the production domain.** Every Vercel deployment gets its own
URL (`app-a1b2c3.vercel.app`, `app-git-branch-user.vercel.app`) and Google only accepts
redirect URIs registered in advance, so preview deployments fail with
`redirect_uri_mismatch`. There is no practical fix — the hashes change every deploy. Password
login still works on previews.

While the consent screen is in **Testing**, only accounts listed under **Test users** can
sign in, and a `*.vercel.app` redirect URI is accepted. Publishing it for anyone to use
requires the redirect domain to be listed under **Authorized domains**, and Google rejects
public-suffix domains such as `vercel.app` — so a custom domain becomes necessary at that
point, though not before. With only `openid`, `email` and `profile` requested, no Google
verification review is needed either way.

---

## Verifying

```bash
# reaches the API directly — expect 200 and a JSON array
curl -s https://<your-api>.up.railway.app/api/v1/tags | head -c 200

# reaches it through the proxy — must return the same
curl -s https://<your-app>.vercel.app/api/v1/tags | head -c 200

# writing without a session is refused
curl -s -o /dev/null -w '%{http_code}\n' -X POST \
  https://<your-app>.vercel.app/api/v1/recipe/create \
  -H 'Content-Type: application/json' -d '{"title":"x"}'   # expect 401

# anonymous browsing does not hand out a session cookie
curl -s -i https://<your-app>.vercel.app/api/v1/tags | grep -i set-cookie   # expect nothing
```

Then in a browser: register with a password, sign out, sign in with Google, create a recipe,
publish it, and open it in a private window to confirm a signed-out visitor can read it but
sees no Edit or Delete.

## When it goes wrong

| Symptom | Cause |
|---|---|
| `UnknownHostException: postgres:…@…railway.internal` | Credentials are embedded in `DB_URL`. JDBC does not accept them there — use `PGHOST`/`PGPORT`/`PGDATABASE` and pass user and password separately |
| `UnknownHostException` on the bare hostname | The services are in different Railway projects — `*.railway.internal` is scoped to one project and environment. Move Postgres into the API's project. Do not reach for an IPv6 JVM flag |
| `Network is unreachable` calling Google's token endpoint | `-Djava.net.preferIPv6Addresses=true` is set. Railway's public egress is IPv4-only. Remove it |
| API boots then dies on the database | `SPRING_PROFILES_ACTIVE` not set to `prod`, or `DB_URL` missing the `jdbc:` prefix |
| Every UI request 404s | `API_ORIGIN` unset or wrong on Vercel, or set but not redeployed |
| `404 DNS_HOSTNAME_RESOLVED_PRIVATE` from Vercel | `API_ORIGIN` points at `*.railway.internal`. Vercel is outside Railway's private network — use the public `*.up.railway.app` domain. Affects every API call, not just sign-in |
| `redirect_uri_mismatch` | The console URI and `OAUTH_REDIRECT_URI` differ — compare literally |
| Google works, then you land signed out | Redirect URI points at Railway rather than the Vercel domain |
| Signed in on Chrome, not Safari | `COOKIE_SECURE` not `true`, or a cookie being set cross-origin |
| CORS errors in the console | Should not happen — everything is same-origin through the proxy. If it does, something is calling the Railway domain directly |
