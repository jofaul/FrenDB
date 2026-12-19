# FrenDB
An App (turned Compose Multiplatform) I want to make for fun, for the FrenDB project we never really got started :)

FrenDB keeps track of who you know and where you met them. It runs on
**Android, iOS, desktop (Windows/macOS/Linux) and the web** from one Compose
Multiplatform code base.

It is **offline-first**: all data lives in a local database on the device and
the app works without a network. Optionally, devices stay in sync through a
FrenDB server you run yourself (see [Sync](#sync)).

## Features
- **Map** of people and the places, schools, workplaces and parties that connect
  them. Switch between *People* (who knows whom) and *All* (including the
  connecting places). Tap a node to highlight its connections, tap again or use
  *Details* to open it, long-press to edit or delete.
- **List** with search and type filters.
- **Entries** with name, type, details and relations ("Alice knows Bob via
  Riverside High, 2010 – 2014"). Related entries are picked with a searchable
  field.
- **Delete with undo**, also from the map and the details screen.
- **Settings**
  - *Current user*: the map centers on this person.
  - *Entity types*: add your own types; unused custom types can be deleted.
  - *Export / import backup*: save everything to a JSON file and restore it on
    any device. Importing replaces the current data.
  - *Load test data*: replaces the data with a small sample dataset to try the
    app out.
  - *Delete all data*.
  - *Sync*: connect to a FrenDB server to keep several devices in sync.

A fresh install starts empty; use *Settings → Load test data* for sample data.

## Project layout
| Module | What it is |
|---|---|
| `shared/` | All app code: UI, view model, Room database, backup, sync. `commonMain` holds almost everything; `androidMain`, `desktopMain`, `iosMain` and `wasmJsMain` hold the platform entry points, database location and small platform bits (date formatting, dynamic colors, saving files). |
| `androidApp/` | The Android application (manifest, icons, `Application`, `MainActivity`). |
| `iosApp/` | The iOS app shell (SwiftUI hosting the shared UI), as an XcodeGen spec. |
| `sqliteWebWorker/` | The SQLite WASM web worker the web app's database runs in. |
| `syncProtocol/` | The sync wire format (JSON types) shared by the app and the server. |
| `server/` | The sync server: Ktor + PostgreSQL, with a Dockerfile and docker-compose setup. |

Storage per platform (Room 3 everywhere):

| Platform | Database | Preferences |
|---|---|---|
| Android | app database dir, `frendb.db` (same file as before) | SharedPreferences `frendb_prefs` |
| iOS | Documents, `frendb.db` | NSUserDefaults |
| Desktop | `~/.frendb/frendb.db` (override with `FRENDB_DATA_DIR`) | java.util.prefs |
| Web | Origin Private File System (OPFS), via SQLite WASM | localStorage |

## Building and running
Requires JDK 17+. Open the project in Android Studio / IntelliJ IDEA, or:

```
# Android
./gradlew :androidApp:assembleDebug          # APK in androidApp/build/outputs/apk/debug
./gradlew :androidApp:testDebugUnitTest      # Robolectric UI flow test

# Desktop
./gradlew :shared:run                        # run the app
./gradlew :shared:packageDistributionForCurrentOS   # installer (dmg/msi/deb)

# Web
./gradlew :shared:wasmJsBrowserDevelopmentRun        # dev server with reload
./gradlew :shared:wasmJsBrowserDistribution          # static site in shared/build/dist/wasmJs/productionExecutable

# Tests (database, repository, migration, sync, map layout)
./gradlew :shared:desktopTest
./gradlew :server:test
```

Both test tasks start a throwaway PostgreSQL for the sync tests (see
[Developing the server](#developing-the-server)).

**iOS** (needs a Mac with Xcode): `brew install xcodegen`, then `cd iosApp && xcodegen`,
open `iosApp.xcodeproj` and run. The Xcode build calls Gradle to compile the
shared framework. Room's code generation for iOS only runs on macOS.

The web build needs a browser with OPFS support (all current browsers). Serve
the distribution folder from any static web server; no special headers are needed.

`AppFlowTest` drives the real Android app on Robolectric and writes screenshots
of each step to `androidApp/build/screenshots`.

## Sync
Every device keeps its own copy of the data and keeps working offline. When it
can reach your FrenDB server, it sends its changes and downloads the changes of
the other devices. An account on the server holds one dataset: all devices
connected to the same account show the same data.

### Running the server
You need a machine with Docker (with Compose) and a domain name that points at
it.

```
cd server
cp .env.example .env    # set FRENDB_DB_PASSWORD and FRENDB_DOMAIN
docker compose --profile https up -d --build
docker compose exec server frendb-server create-account alice
```

This starts PostgreSQL, the server and [Caddy](https://caddyserver.com), which
gets an HTTPS certificate for `FRENDB_DOMAIN` (ports 80 and 443 must be
reachable). `create-account` prints the account's access token once; the
server stores only a hash of it.

Then, on each device: *Settings → Sync*, enter `https://<your domain>` and the
token, and tap *Connect*. The data already on a device is merged into the
account, so connecting never deletes anything. Create one account per person
(or per dataset) and use its token on all of that person's devices.

**Using your own reverse proxy instead of Caddy:** run `docker compose up -d
--build` without the profile. The server then listens on `127.0.0.1:8080` only
(change it with `FRENDB_PUBLISH`). For example, with an existing Caddy:

```
frendb.example.com {
    reverse_proxy 127.0.0.1:8080
}
```

Use HTTPS: the token is sent with every request. The Android app accepts plain
HTTP only for `localhost` and the emulator's host address `10.0.2.2`, and the
iOS app only for local network names.

**The web app** calls the server from the browser, so the server must allow the
web app's address: set `FRENDB_CORS_ORIGINS=https://<where the web app is
served>` in `.env` and restart with `docker compose up -d`.

#### Managing accounts
Run these with `docker compose exec server frendb-server <command>`:

| Command | What it does |
|---|---|
| `create-account NAME` | Creates an account and prints its token. |
| `rotate-token NAME` | Replaces the token, e.g. after a device was lost. Every device has to reconnect with the new token. |
| `list-accounts` | Lists the accounts. |
| `delete-account NAME` | Deletes the account and all of its data on the server (not on the devices). |

#### Configuration
The server reads environment variables. With Docker, set them in `server/.env`
(see [`.env.example`](server/.env.example)).

| Variable | Default | Meaning |
|---|---|---|
| `FRENDB_DB_URL` | `jdbc:postgresql://localhost:5432/frendb` | PostgreSQL database (set by docker-compose). |
| `FRENDB_DB_USER` / `FRENDB_DB_PASSWORD` | `frendb` / – | Database login. |
| `PORT` | `8080` | HTTP port of the server. |
| `FRENDB_CORS_ORIGINS` | – | Browser origins allowed to call the server, comma-separated, or `*`. Needed for the web app only. |
| `FRENDB_MAX_BODY_MB` | `32` | Largest accepted upload. An import sends all of an account's data at once. |

The database schema is created and updated automatically when the server starts.

#### Backups
All data is in PostgreSQL, so back it up with `pg_dump`:

```
# Back up
docker compose exec -T db pg_dump -U frendb -Fc frendb > frendb.dump

# Restore (replaces everything on the server)
docker compose stop server
docker compose exec -T db pg_restore -U frendb -d frendb --clean --if-exists < frendb.dump
docker compose start server
```

The devices also keep a full copy each, and *Settings → Export backup* still
works. After restoring an older server backup, disconnect and reconnect each
device so it uploads what the backup is missing.

#### Without Docker
`./gradlew :server:installDist` builds the server into
`server/build/install/frendb-server`. Run `bin/frendb-server` from there with
the variables above, against PostgreSQL 16 or newer. Run
`bin/frendb-server help` for the commands.

### How changes are synced
- **When:** the app syncs when it starts, about 2 seconds after each change,
  every 5 minutes while it is open, and when you tap *Sync now*. Without a
  network, changes wait on the device; the app retries after 30 seconds, then
  less often (up to every 5 minutes).
- **How:** a sync first sends the device's waiting changes, then downloads
  everything that changed on the server since the device's last sync. The
  server numbers every change it stores, and the device remembers the last
  number it downloaded. So nothing is missed, even if device clocks are wrong.
- **Conflicts:** each entry, relation and type is one unit. If two devices
  change the same entry, **the change made last wins**, judged by when it was
  made on the device, not when it reached the server. The whole entry is
  replaced: if one device renamed Bob while another edited his details, only
  the later of the two edits is kept. An edit always counts as newer than the
  version it was made from, even on a device whose clock is behind.
  Timestamps more than a minute in the future are treated as "now".
- **Edit vs. delete:** whichever happened later wins. A deleted entry is
  remembered on the server, so a device that was offline for months still
  learns about it.
- **Keeping the data consistent:** if one device deletes Bob while another adds
  "Bob knows Alice", the relation is removed too. A custom type that entries
  still use cannot be deleted; if a device deleted it, it comes back there.
- **Import, *Load test data* and *Delete all data*** replace the data on all
  connected devices (the app warns before doing this). Changes another device
  made *after* that moment are kept.
- **Your unsent changes are never overwritten:** if a download contains an entry
  that has a change on this device that is not sent yet, the device keeps its
  version, sends it, and the server decides with the rule above.
- **Connecting** a device merges its data into the account; nothing is deleted.
  **Disconnecting** keeps the data on the device; connecting again merges again.

### Developing the server
- `./gradlew :server:runDev` starts the server with a throwaway PostgreSQL on
  port 8080 (data in `server/build/dev-postgres`), creates an account `dev` and
  prints its token. Connect the desktop app to `http://localhost:8080`, or the
  Android emulator to `http://10.0.2.2:8080`. With `FRENDB_DB_URL` (and user and
  password) set, it uses that database instead.
- `./gradlew :server:test` and `./gradlew :shared:desktopTest` start their own
  PostgreSQL (from Maven Central, no Docker needed). It refuses to run as root;
  there, or to use an existing server, set `FRENDB_TEST_DB_URL` (for example
  `jdbc:postgresql://localhost:5432/postgres`), `FRENDB_TEST_DB_USER` and
  `FRENDB_TEST_DB_PASSWORD` for a user that may create databases. Each test
  creates and drops its own database.
- `shared/.../sync/ClientServerSyncTest.kt` runs several devices (in-memory
  databases) against the real server and checks that they end up with the
  server's data.

Where things are:

| Part | Code |
|---|---|
| Wire format | `syncProtocol/.../SyncProtocol.kt` |
| API: `GET /health`, `GET /api/v1/account`, `POST /api/v1/sync/push`, `GET /api/v1/sync/pull?cursor=` (Bearer token) | `server/.../Application.kt` |
| Conflict and consistency rules | `server/.../SyncStore.kt`, schema in `server/src/main/resources/db/migration` |
| Device side: change log (`sync_outbox`), push and pull | `shared/.../DataRepository.kt`, `shared/.../sync/SyncEngine.kt` |
| When to sync, settings, Settings screen | `shared/.../sync/SyncScheduler.kt`, `SyncSettings.kt`, `ui/components/SyncSection.kt` |

The app's database moved from schema 1 to 2 for sync (an automatic migration
adds the new columns and tables). Existing installs keep their data.
