# Household sign-in

Status: Approved

Brief: `docs/briefs/2026-12-28-household-sign-in.md`

**[VERIFY]** marks something that relies on Spring, Google or AWS behaviour not confirmed while writing this.
The coder checks the Spring ones against the library source, docs or a test, and reports the result. The
Google and AWS ones are checked by the user during rollout.

## Goal
Today anyone with the address can read, edit and delete the real budget. Afterwards, the deployed app opens
only for Google accounts on a short allowed list. Those people share the one budget exactly as it works now.

## Chosen approach
Google sign-in handled by the server with Spring Security. Each sign-in is stored in the database with Spring
Session JDBC, and the device holds a cookie with a random session ID.

Turned down:
- Signed cookie with nothing stored: sign-out would not stop a copied cookie, and it needs our own signing code.
- Google's in-page button: popups are less dependable in an installed app, and it still needs a session.
- An access gateway in front: extra service, and the App Runner address would stay open.
- Sessions in memory: every redeploy would sign everyone out.

## Out of scope
- Per-person budgets, permissions, or a record of who did what
- A screen for managing access, a list of signed-in devices, "sign out everywhere"
- Passwords or other sign-in providers
- Returning to the same page, or restoring unsaved typing, after signing in again
- Making removal faster than an App Runner settings update

## Acceptance criteria

"Sign-in required" means the app runs with local mode off and the three sign-in settings present. The allowed
list in these examples is `alex@example.com,sam@example.com`.

**Access**
- AC-1: Given sign-in required and no session, when any `/api/**` endpoint other than those in the API section
  is called (for example `GET /api/savings/accounts`, or `POST /api/transactions` with a valid CSRF token), then
  the response is 401 and nothing is read or changed.
- AC-2: Given sign-in required and no session, when the app is opened at any route, then only the sign-in page
  shows, with no navigation tabs, and the only `/api` request sent is `GET /api/auth/status`.
- AC-3: Given Google returns the verified email `alex@example.com`, when sign-in completes, then the browser is
  redirected to `/`, this month's budget shows, and `/api` requests succeed.
- AC-4: Given Google returns `Alex@Example.com` and the list holds ` alex@example.com ` (capitals and spaces
  differ), then sign-in succeeds.
- AC-5: Given Google returns `other@example.com`, then the browser is redirected to `/?signin=denied`, the page
  shows "This account doesn't have access", no signed-in session exists, and `/api` still returns 401.
- AC-6: Given Google returns an allowed email whose `email_verified` is false or missing, then the result is the
  same as AC-5.
- AC-7: Given the person cancels at Google or the sign-in fails, then the browser is redirected to
  `/?signin=failed` and the page shows "Sign-in didn't finish. Please try again."
- AC-8: Given a message from AC-5 or AC-7 is showing, then `signin` is removed from the address, and reloading
  shows the sign-in page without the message.
- AC-9: When sign-in starts, then the redirect to Google includes `prompt=select_account` and a `redirect_uri`
  ending `/api/auth/callback/google`.
- AC-10: Given two allowed people are signed in, when one adds a transaction, then the other can see and edit it.

**Staying signed in, sign-out and removal**
- AC-11: Given a session last used 29 days ago, when it is used, then the request succeeds and its 30 days start
  again.
- AC-12: Given a session last used more than 30 days ago, when it is used, then the response is 401.
- AC-13: Given a signed-in device, when the server restarts on the same database, then it is still signed in.
- AC-14: Given a signed-in device, when `GET /api/auth/status` is called, then the response sets the session
  cookie again with the same session ID and a fresh `Max-Age`, so a daily user is not signed out on day 30.
- AC-15: Given a signed-in device, when "Sign out" is pressed, then the sign-in page shows, the session row is
  gone, and a request using the old cookie returns 401.
- AC-16: Given Sam has a valid session, when the server restarts with a list that omits Sam, then Sam's next
  `/api` request returns 401 and Sam's session is deleted. Alex is unaffected.
- AC-17: The session cookie is `HttpOnly`, `Secure`, `SameSite=Lax` and `Path=/`.

**Expiry while using the app**
- AC-18: Given the app is open and signed in, when any `/api` request returns 401 or 403, then a dialog that
  cannot be dismissed says "You've been signed out. If you were saving something, that change was not saved." and
  offers "Sign in with Google". This includes requests whose own error is swallowed by an empty `catch {}`.
- AC-19: Given sign-in required and a signed-in session, when a POST, PUT or DELETE arrives without a valid CSRF
  token, then the response is 403 and nothing changes. Without a signed-in session, it is 401.

**Local and misconfigured runs**
- AC-20: Given `mvn spring-boot:run`, with no profile or with `-Dspring-boot.run.profiles=neon`, then the app
  opens with no sign-in page and no "Sign out" button, and needs no sign-in settings.
- AC-21: Given `docker-compose up --build`, then `http://localhost:8080` opens with no sign-in.
- AC-22: Given the packaged jar or image without `BUDGET_AUTH_LOCAL_MODE=true`, under any profile or none, then
  sign-in is required.
- AC-23: Given local mode is off and any of the three sign-in settings is missing or blank, or the list contains
  no entry with an `@`, then the app does not start. The error names each missing setting and prints no values.
- AC-24: Given local mode is on, then the server listens on `127.0.0.1` only, unless a different local bind
  address is set explicitly.
- AC-25: Given local mode is on, when a request's host is not `localhost`, `127.0.0.1` or `[::1]` (for example
  `budget.example.com`), then the response is 403 for every path.

**Everything else**
- AC-26: `GET /actuator/health` works signed out and returns only the status, with no `components` or `details`.
  Any other `/actuator/**` path is refused.
- AC-27: Given the device is offline when the app opens, then the offline banner shows with "Can't reach the
  budget app" and a "Try again" button. When the connection returns, the app checks again by itself.
- AC-28: All existing budget data is unchanged by the upgrade, and all existing tests pass in local mode.

## Design

### How local and deployed runs are told apart

Both the documented Neon run and App Runner use the `neon` profile, so a profile cannot decide this:

| Run | Profile | Started by | Sign-in |
|-----|---------|-----------|---------|
| `mvn spring-boot:run` | none | Maven plugin | Off |
| `mvn spring-boot:run -Dspring-boot.run.profiles=neon` | `neon` | Maven plugin | Off |
| `docker-compose up --build` | none | image + compose settings | Off |
| App Runner | `neon` (`SPRING_PROFILES_ACTIVE`) | image | **Required** |
| App Runner with the profile lost or wrong | any | image | **Required** |

One property, `budget.auth.local-mode`, decides, and it defaults to `false`. The Maven plugin's `run` goal sets it
to `true` as a system property. That setting exists only when Maven launches the app and is not packaged in the
jar. The documented commands do not change.

If local mode were ever switched on in App Runner by mistake, the `127.0.0.1` binding (AC-24) makes the app
unreachable, and the host check (AC-25) refuses the public address even if the binding was also overridden.

### Settings

| Environment variable | Property | Needed |
|---|---|---|
| `BUDGET_AUTH_GOOGLE_CLIENT_ID` | `budget.auth.google-client-id` | Deployed |
| `BUDGET_AUTH_GOOGLE_CLIENT_SECRET` | `budget.auth.google-client-secret` | Deployed |
| `BUDGET_AUTH_ALLOWED_EMAILS` | `budget.auth.allowed-emails` (comma-separated) | Deployed |
| `BUDGET_AUTH_PUBLIC_URL` | `budget.auth.public-url` | Optional fallback, see "HTTPS" |
| `BUDGET_AUTH_LOCAL_MODE` | `budget.auth.local-mode` (default `false`) | docker-compose only |
| `BUDGET_AUTH_LOCAL_BIND_ADDRESS` | `budget.auth.local-bind-address` (default `127.0.0.1`) | docker-compose only |

Map each one with an explicit placeholder in `application.properties`, for example
`budget.auth.google-client-id=${BUDGET_AUTH_GOOGLE_CLIENT_ID:}`. Spring's automatic mapping would expect
different variable names.

Also in `application.properties`:

```properties
spring.session.timeout=30d
spring.session.jdbc.initialize-schema=never
spring.session.jdbc.cleanup-cron=0 0 4 * * *
server.servlet.session.cookie.name=BUDGET_SESSION
server.servlet.session.cookie.max-age=400d
server.servlet.session.cookie.path=/
server.servlet.session.cookie.http-only=true
server.servlet.session.cookie.secure=true
server.servlet.session.cookie.same-site=lax
server.forward-headers-strategy=framework
management.endpoint.health.show-details=never
```

- The server's 30 days decide expiry. The cookie only has to outlive that, and 400 days is the longest Chrome
  allows.
- `Lax`, not `Strict`: the return from Google must carry the cookie.
- Cleanup runs daily, not every minute, so it does not keep Neon awake.
- [VERIFY] These names in Spring Boot 4.1, and that the cookie settings reach Spring Session's cookie.

### Data model

New file `022-create-spring-session-tables.yaml`, included last in the master changelog. No existing table or row
is touched. An older version of the app ignores the new tables, so either version can run against the database.

`spring_session`, changeSet `id: 22`, written as `createTable`:

| Column | Type | Null |
|---|---|---|
| `primary_id` | `CHAR(36)`, primary key | no |
| `session_id` | `CHAR(36)`, unique index | no |
| `creation_time` | `BIGINT` | no |
| `last_access_time` | `BIGINT` | no |
| `max_inactive_interval` | `INT` | no |
| `expiry_time` | `BIGINT`, index | no |
| `principal_name` | `VARCHAR(100)`, index | yes |

`spring_session_attributes`, changeSet `id: 23`:

| Column | Type | Null |
|---|---|---|
| `session_primary_id` | `CHAR(36)`, FK to `spring_session.primary_id`, `ON DELETE CASCADE` | no |
| `attribute_name` | `VARCHAR(200)` | no |
| `attribute_bytes` | `BYTEA` | no |

Primary key: (`session_primary_id`, `attribute_name`). Write this table as a Liquibase `sql` change with plain
`CREATE TABLE`, unlike the existing files. Liquibase may turn a binary type into `oid` on PostgreSQL, which Spring
Session cannot use, while a literal `BYTEA` works on PostgreSQL and H2. [VERIFY] The columns against the
`schema-postgresql.sql` shipped in the Spring Session version used.

There is no entity or repository. Spring Session owns these tables.

### API

| Method and path | Signed out? | Result |
|---|---|---|
| `GET /api/auth/status` | Yes | 200, body below. Never 401. |
| `GET /api/auth/login/google` | Yes | 302 to Google |
| `GET /api/auth/callback/google` | Yes | 302 to `/`, `/?signin=denied` or `/?signin=failed` |
| `POST /api/auth/logout` | Yes | 204. Needs a CSRF token. |

```json
{ "signInRequired": true, "signedIn": false }
```

In local mode, status returns `{ "signInRequired": false, "signedIn": true }` and the other three return 404.

401 and 403 bodies on `/api/**` use the app's existing shape:
`{ "message": "Please sign in." }` and `{ "message": "Request refused. Please sign in again." }`.

Everything is under `/api/auth/` because the service worker's `navigateFallbackDenylist` and the Vite proxy already
cover `/api/`. **`vite.config.js` and `SpaController` do not change.**

### Backend logic

**Dependencies** (names confirmed in the Boot 4.1.0 dependency list): `spring-boot-starter-security-oauth2-client`,
`spring-boot-starter-session-jdbc`, and `spring-boot-starter-security-oauth2-client-test` in test scope. [VERIFY]
The test starter includes Spring Security's MockMvc support. If not, use `spring-boot-starter-security-test`.

**`pom.xml`**
- `spring-boot-maven-plugin` in the main `<build>`: add
  `<systemPropertyVariables><budget.auth.local-mode>true</budget.auth.local-mode></systemPropertyVariables>`.
  [VERIFY] It applies to `run`, combines with `spring-boot.run.profiles=neon`, and does not affect the packaged jar.
- `maven-surefire-plugin`: the same system property, so existing tests run without sign-in. Sign-in tests override
  it with `@SpringBootTest(properties = ...)`, which takes priority.

**`com.budget.config.AuthProperties`** (`@ConfigurationProperties("budget.auth")`)
- Holds the settings above and validates them at startup (AC-23). Validation is skipped in local mode.
- `isAllowed(String email)`: trims and lower-cases both sides with `Locale.ROOT`, then needs an exact match. Null is
  not allowed.
- Never logs the secret or the email list.

**`com.budget.config.SecurityConfig`** defines one `SecurityFilterChain` that branches on `localMode`, so no
property value can leave the app with no chain.

*Local mode:* permit everything, no CSRF, stateless, with `LocalHostOnlyFilter` first. The filter returns 403
unless `request.getServerName()` is a local name and the raw `Host` header, if present, is one too, ignoring the
port. Checking both stops a forwarded header from faking it. A `WebServerFactoryCustomizer`, ordered after Boot's
own, sets the bind address to `local-bind-address` in local mode only.

*Sign-in required:*
- **Rules, in order:** permit `/api/auth/**`, require sign-in for `/api/**`, permit `/actuator/health`, deny
  `/actuator/**`, permit the rest. The rest is the app's screens and static files, which hold no budget data.
- **CORS:** `cors(withDefaults())`, so the existing `corsFilter` bean keeps working. `CorsConfig` does not change.
- **CSRF:** the single-page-app setup, `csrf(c -> c.spa())`. It sends an `XSRF-TOKEN` cookie, which axios returns as
  `X-XSRF-TOKEN` without frontend code. [VERIFY] Method name in Spring Security 7.1, and that
  `GET /api/auth/status` sets the cookie.
- **Errors:** the entry point returns the 401 JSON and never redirects. The access-denied handler returns 401 when
  nobody is signed in and 403 otherwise.
- **No request cache,** so refused requests do not create sessions.
- **Google client:** built in code from `CommonOAuth2Provider.GOOGLE`, registration ID `google`, scopes `openid` and
  `email` only, passed to `oauth2Login` through an in-memory `ClientRegistrationRepository`. Do not store Google
  access tokens in the session.
- **Paths:** authorization base `/api/auth/login`, callback `/api/auth/callback/*`. Set `loginPage("/")` so Spring
  does not generate its own page.
- **Account chooser:** a `DefaultOAuth2AuthorizationRequestResolver` that adds `prompt=select_account` and keeps
  PKCE on.
- **Email check at sign-in:** a custom OIDC user service calls the default one, then throws
  `OAuth2AuthenticationException` with error code `email_not_allowed` unless `email_verified` is true and
  `isAllowed(email)`.
- **Failure handler:** invalidates the session, then redirects to `/?signin=denied` for `email_not_allowed` and
  `/?signin=failed` for anything else. Logs the error code, not the email.
- **Success handler:** sets the session's idle limit to `spring.session.timeout` and redirects to `/`.
- **Unfinished sign-ins:** when the request to Google is saved and nobody is signed in, set that session's idle limit
  to 10 minutes, so abandoned attempts do not stay for 30 days.
- **Logout:** `/api/auth/logout`, invalidates the session, clears the cookie, returns 204.

**`com.budget.config.AllowedEmailFilter`** runs before Spring's `AnonymousAuthenticationFilter` on every request. If
the signed-in email is no longer allowed, it invalidates the session, clears the security context and continues as
signed out. Create it inside `SecurityConfig`, not as a bean, or Spring Boot also registers it outside the chain.
The same applies to `LocalHostOnlyFilter`.

**`com.budget.controller.AuthController`** serves `GET /api/auth/status`. When someone is signed in, it writes the
session cookie again with the current session ID through the `CookieSerializer` bean (AC-14). Spring Session
otherwise sets the cookie only when the session is created. [VERIFY] That bean is available to inject. If not,
define a `DefaultCookieSerializer` bean with the same cookie settings.

**HTTPS behind App Runner:** the return address sent to Google must be the public HTTPS one.
`forward-headers-strategy=framework` gets this from App Runner's `X-Forwarded-Proto` header. [VERIFY, rollout] If App
Runner does not send it, Google shows `redirect_uri_mismatch`. The app stays locked, not open. The fix is to set
`BUDGET_AUTH_PUBLIC_URL`. When set, the redirect is `<public-url>/api/auth/callback/google`, with any trailing slash
removed. When blank, it is `{baseUrl}/api/auth/callback/{registrationId}`.

**`docker-compose.yml`**, `app` service: set `BUDGET_AUTH_LOCAL_MODE: "true"` and
`BUDGET_AUTH_LOCAL_BIND_ADDRESS: 0.0.0.0`, and publish the port as `127.0.0.1:8080:8080`. The container must listen
on all of its own addresses, so the published port is what limits access to this computer.

### Frontend

**`services/api.js`**: add `authApi.getStatus()` and `authApi.signOut()`. Do not add the interceptor here, because
`api.test.js` mocks axios without `interceptors`.

**`services/authInterceptor.js`** (new): `installAuthInterceptor(api, onSignedOut)`. On a 401 or 403 response it calls
`onSignedOut()`. It always rejects the error, so existing error handling still runs. `main.js` installs it after
Pinia, with `authStore.markExpired`.

**`stores/auth.js`** (new)
- State: `status` (`loading`, `signedIn`, `signedOut` or `unavailable`), `signInRequired`, `expired`, and `notice`
  (`denied`, `failed` or null). Read `notice` from `window.location.search` when the module loads, before the router
  changes the address.
- `load()`: calls status and sets the state. A network error or 5xx sets `unavailable`.
- `markExpired()`: sets `expired` only when `status` is `signedIn`.
- `signIn()`: `window.location.assign('/api/auth/login/google')`.
- `signOut()`: on success, or on 401 or 403, goes to `/` with a full page load, which clears all loaded budget data.
  On a network error it stays signed in and shows "Couldn't sign out. Check your connection and try again."

**`components/SignInPage.vue`** (new): app name, any notice, and a "Sign in with Google" button (`mdi-google`).

**`App.vue`**
- Call `auth.load()` on start. Render the tabs and `<router-view>` only when `status` is `signedIn`. Views load data
  when they mount, so this also prevents early requests.
- `loading`: progress indicator. `signedOut`: `SignInPage`. `unavailable`: the AC-27 message and button. Call `load()`
  again when `isOnline` changes to true while `unavailable`.
- Keep the offline banner and update snackbars in every state.
- Add a "Sign out" icon button (`mdi-logout`, `aria-label="Sign out"`) when `signInRequired` is true.
- Add the AC-18 dialog, `persistent`, shown while `expired`.
- After `router.isReady()`, remove `signin` from the query with `router.replace`.
- Leave the `viewMode` logic unchanged. No route is added.

### `deploy.ps1`

The coder's guard blocks this file, so **the user or the main conversation applies this part**. In order:

1. **Before building**, find the service and read only the *names* of its environment variables and secrets, never
   the values. Stop if any of the three required settings is absent, or if `BUDGET_AUTH_LOCAL_MODE` is present. Stop
   if the service is not `RUNNING`, with a message to resume it.
2. Check `$LASTEXITCODE` after `docker build`, `docker tag` and `docker push`, and stop on failure. Today a failed
   build is reported as OK and the previous image can be deployed again.
3. Keep the operation ID from `start-deployment` and check its exit code.
4. Poll `aws apprunner list-operations` every 15 seconds, for up to 20 minutes, until that operation ends. Anything
   but `SUCCEEDED` is a failure. [VERIFY] Status names.
5. Check the service's own HTTPS address with `curl.exe`, discarding response bodies except for status:
   - `GET /api/savings/accounts` returns 401
   - `GET /api/auth/status` contains `"signInRequired":true`
   - `GET /actuator/health` returns 200
6. Print "Deployment complete" only if all of these pass. Otherwise exit 1 with: "The new version is not confirmed.
   The previous version may still be running. If that is the version without sign-in, the app is still open to
   anyone."

## Rollout (by hand, in order)

Do not put real values in the repository, this spec or chat.

**1. Google Cloud**

"Sign in with Google" works only for apps registered with Google, and Google Cloud is the website where you register
them. Nothing moves there: the app stays on AWS and the data stays in Neon.

*What you need*
- A normal Google account. It will own the registration, so use one you will keep. It does not have to be on the
  allowed list.
- You will be asked to accept Google's terms, and Google may require 2-step verification on that account.
- [VERIFY] Basic sign-in is free and needs no billing account. If Google offers a free trial that asks for a card,
  skip it.

[VERIFY] Google renames its menus from time to time. If a name below does not match, look for the screen that does
what the step describes, or use the search box at the top of the page.

*A. Find the app's address*
1. Sign in to the AWS console, choose the region the app is deployed in (`us-east-1` unless you changed it), and open
   **App Runner**.
2. Open the service `budget-by-defo-service` and copy its **Default domain**. It ends in `awsapprunner.com`.
3. If people open the app at a different address, such as your own domain, note that one as well.

*B. Create a project.* A project is a folder that holds the registration.
1. Go to `https://console.cloud.google.com`, sign in and accept the terms.
2. Open the project picker at the top of the page and choose **New project**.
3. **Project name:** `Budget App`. **Location** or **Organization:** leave as it is.
4. Choose **Create**, then check that the project picker shows `Budget App`.

*C. Set up the consent screen.* This describes the app to people when they sign in.
1. In the menu, open **APIs & Services**, then **OAuth consent screen**. It may open as **Google Auth Platform**.
   Choose **Get started** if it is offered.
2. **App name:** `Budget App`. **User support email:** your own address. People signing in may be able to see both.
3. **Audience** or **User type:** **External**. This lets ordinary Google accounts reach the sign-in. The app's own
   allowed list still decides who gets in.
4. **Contact information** or **Developer contact:** your own address.
5. Accept the user data policy and choose **Create** or **Save**.
6. Leave everything else blank, including the logo, home page, privacy policy and authorised domains. A logo can
   trigger a Google review. If asked about **Scopes** or **Data access**, add nothing, or only `openid` and `email`.
   Test users are not needed.

*D. Leave it in "Testing".* Do not publish. Google keeps **Publish app** disabled until the Branding page is complete, and
its help pages require home page, privacy policy and terms links for published apps. This app does not need any of that:
it asks only for `openid` and `email`, and for such apps Google says that, even in "Testing", people do not need to be
listed as test users, see no warning and are not cut off after 7 days
([Manage App Audience](https://support.google.com/cloud/answer/15549945)). The app's own allowed list still decides who
gets in. Asking for any other scope would end this exception.

*E. Create the client.* This gives you the ID and secret that the app uses to identify itself to Google.
1. First, open the App Runner settings from step 2 below in a second browser tab, so the secret can go straight there.
2. In Google Cloud, open **Clients**, or **APIs & Services** then **Credentials**. Choose **Create client**, or
   **Create credentials** then **OAuth client ID**.
3. **Application type:** **Web application**. **Name:** `Budget App web`. Only you see this name.
4. **Authorised JavaScript origins:** leave blank.
5. **Authorised redirect URIs:** choose **Add URI** and enter the address from part A in this form, with `https://` at
   the start and no slash at the end:
   `https://<app address>/api/auth/callback/google`
   If people use more than one address, add one line for each. A single wrong character makes Google show
   `redirect_uri_mismatch`.
6. Choose **Create**. Google shows a **Client ID** and a **Client secret**.

*F. Copy the ID and secret*
1. Paste each one directly into App Runner, as described in step 2.
2. Treat the secret like a password. Never put it in the repository, a document, a screenshot or a chat, including one
   with Claude. The client ID is not secret.
3. Google may show the secret only once, so do not close the window until it is saved in App Runner. If you lose it,
   open the client in Google Cloud, create a new secret and use that one instead.

[VERIFY] A new client or a changed redirect URI can take from a few minutes to a few hours to start working.

**2. App Runner settings**
1. If the service is paused, resume it first. [VERIFY] A paused service cannot be edited. The old version is open to
   anyone from this point until step 3 succeeds.
2. Add `BUDGET_AUTH_GOOGLE_CLIENT_ID`, `BUDGET_AUTH_GOOGLE_CLIENT_SECRET` and `BUDGET_AUTH_ALLOWED_EMAILS`. Leave the
   existing settings alone, and do not add either `LOCAL` setting. The version running now ignores these.
3. Wait for the update to finish.
4. To keep the app offline until release, pause it now, after the settings are saved.

**3. Deploy**
- *Not paused:* run `deploy.ps1`. The app stays open until the script confirms the lock.
- *Paused:* resume it, then run `deploy.ps1` straight away. The old version is open while the script builds and rolls
  out. If the deployment fails, pause it again.

**4. Check by hand**
- In a private window: only the sign-in page shows. An allowed account gets in. Another account sees "This account
  doesn't have access".
- On each phone with the app installed: tap "Reload" if the update message appears. Until then, the old cached app may
  show "Unable to connect to server". Then sign in, close the app fully and reopen it. It should still be signed in.
- If anyone uses an iPhone, repeat that from its home-screen icon. This is untested.
- On a narrow phone, the tabs and "Sign out" button all fit.

**Later**
- *Removing someone:* edit `BUDGET_AUTH_ALLOWED_EMAILS` and save. They are locked out when the update finishes,
  probably a few minutes later. Check that it succeeded, because a failed update leaves the old list active.
- *Rolling back:* any version from before this feature is open to anyone. Pause the service instead.

## Files to change

| File | New/Edit | Change |
|------|----------|--------|
| `backend/pom.xml` | Edit | Three dependencies, local mode for `run` and tests |
| `backend/src/main/resources/application.properties` | Edit | Settings above |
| `backend/src/main/resources/db/changelog/022-create-spring-session-tables.yaml` | New | Two tables |
| `backend/src/main/resources/db/changelog/db.changelog-master.yaml` | Edit | Include 022 |
| `backend/src/main/java/com/budget/config/AuthProperties.java` | New | Settings, validation, email match |
| `backend/src/main/java/com/budget/config/SecurityConfig.java` | New | Filter chain, Google client, handlers, bind address |
| `backend/src/main/java/com/budget/config/AllowedEmailFilter.java` | New | Per-request list check |
| `backend/src/main/java/com/budget/config/LocalHostOnlyFilter.java` | New | Local mode host check |
| `backend/src/main/java/com/budget/controller/AuthController.java` | New | Status endpoint |
| `backend/src/main/java/com/budget/dto/AuthStatusDTO.java` | New | Status response |
| `docker-compose.yml` | Edit | Local mode, port limited to this computer |
| `frontend/src/services/api.js` | Edit | `authApi` |
| `frontend/src/services/authInterceptor.js` | New | 401 and 403 handling |
| `frontend/src/stores/auth.js` | New | Sign-in state |
| `frontend/src/components/SignInPage.vue` | New | Sign-in page |
| `frontend/src/App.vue` | Edit | Gate, sign-out, expiry dialog |
| `frontend/src/main.js` | Edit | Install the interceptor |
| `deploy.ps1` | Edit | Safeguards. **Not by the coder.** |
| `README.md`, `CLAUDE.md` | Edit | See Documentation |

## Existing behaviour affected
- **Budget endpoints, stores and views:** no changes. In local mode they behave as they do now.
- **Existing integration tests:** they send no session or CSRF token, and pass only because surefire turns local mode
  on.
- **Local network access:** a local run can no longer be opened from another device through port 8080.
- **Running from an IDE:** starting `BudgetApplication` directly, outside Maven, stops with the AC-23 error unless
  `BUDGET_AUTH_LOCAL_MODE=true` is set.
- **Local runs against Neon:** starting this version locally with the `neon` profile applies migration 022 to the real
  database, before any deployment. This is safe, as described under Data model.
- **Health check:** returns less detail. The Dockerfile check needs only the status.
- **Static file caching:** `index.html` and `sw.js` must still be sent with `Cache-Control: no-cache`, not Spring
  Security's default `no-store`. [VERIFY]

## Documentation

**README.md**
- "Run the Backend (Local DB)" and "(Neon DB)": commands stay the same. Add that Maven runs skip sign-in and accept
  connections only from the same computer.
- "App Runner Environment Variables": add the three required settings and the optional `BUDGET_AUTH_PUBLIC_URL`. Say
  that the `LOCAL` settings must never be set there.
- "Deployment": add a "Google sign-in setup" section with the full guide from Rollout step 1, parts A to F. Keep the
  `<app address>` placeholder, and replace each `[VERIFY]` tag with plain wording such as "at the time of writing".
  Point to the "App Runner Environment Variables" table where the guide refers to step 2.
- "Deployment": also add how to add or remove someone, and the rollback warning.

**CLAUDE.md**
- "Tech Stack": add Spring Security and Spring Session JDBC.
- "Running the App": local mode comes from the Maven plugin, not from a profile.
- "Deployment": required settings, and the check at the end of `deploy.ps1`.
- "Database Migrations": 001-022. The session tables belong to Spring Session.
- "Key Architectural Decisions": new "Household Sign-in" entry covering local mode, the per-request list check, why
  auth paths sit under `/api/auth`, and the cookie renewal. Add that new endpoints must be under `/api` to be
  protected. Also: if every signed-in request fails with 500 after a major Spring upgrade, delete the rows in
  `spring_session`, which signs everyone out.
- "API Quick Reference": the four auth endpoints.

## Assumptions
- `docker-compose up` counts as running on your own computer, so it skips sign-in.
- Nobody has said whether anyone uses an iPhone. It is a manual check, not a requirement.
- The App Runner address and any custom domain are not in the repository, so the user supplies them.
- After signing in again, landing on this month's budget is fine, as in the brief's example.
- Each person's Google email must match the list exactly, apart from capitals and surrounding spaces.
- App Runner settings follow the README. The live configuration was not checked.

## Open questions
None.
