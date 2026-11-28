# FrenDB
An App (turned Compose Multiplatform) I want to make for fun, for the FrenDB project we never really got started :)

FrenDB keeps track of who you know and where you met them. It runs on
**Android, iOS, desktop (Windows/macOS/Linux) and the web** from one Compose
Multiplatform code base.

It is **offline-first**: all data lives in a local database on the device and
the app never talks to a server. The data layer is prepared for syncing with an
API later (see [Sync](#sync-preparation)), but sync is turned off.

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

A fresh install starts empty; use *Settings → Load test data* for sample data.

## Project layout
| Module | What it is |
|---|---|
| `shared/` | All app code: UI, view model, Room database, backup, sync. `commonMain` holds almost everything; `androidMain`, `desktopMain`, `iosMain` and `wasmJsMain` hold the platform entry points, database location and small platform bits (date formatting, dynamic colors, saving files). |
| `androidApp/` | The Android application (manifest, icons, `Application`, `MainActivity`). |
| `iosApp/` | The iOS app shell (SwiftUI hosting the shared UI), as an XcodeGen spec. |
| `sqliteWebWorker/` | The SQLite WASM web worker the web app's database runs in. |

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
```

**iOS** (needs a Mac with Xcode): `brew install xcodegen`, then `cd iosApp && xcodegen`,
open `iosApp.xcodeproj` and run. The Xcode build calls Gradle to compile the
shared framework. Room's code generation for iOS only runs on macOS.

The web build needs a browser with OPFS support (all current browsers). Serve
the distribution folder from any static web server; no special headers are needed.

`AppFlowTest` drives the real Android app on Robolectric and writes screenshots
of each step to `androidApp/build/screenshots`.

## Sync preparation
Nothing is sent anywhere yet. What is in place for a future API:

- Every data row has an `updated_at` timestamp (epoch millis) for
  last-write-wins conflict resolution.
- Every local change is written to the `sync_outbox` table in the same
  transaction as the change itself (upsert/delete per row; import, *Load test
  data* and *Delete all data* record one "full replace" instead).
- `sync_state` stores the server cursor of the last pull.
- `shared/.../sync/`: `SyncApi` (push changes / pull changes since a cursor)
  with DTOs, `NoOpSyncApi` (the default), `KtorSyncApi` (HTTP client with JSON,
  placeholder endpoints `POST sync/push` and `GET sync/pull`) and `SyncEngine`
  (pushes the outbox, applies pulled rows with last-write-wins, never re-records them).
- `SyncConfig(enabled = false)` in `AppContainer`. To try it against a server,
  pass `SyncConfig(enabled = true, baseUrl = ..., authToken = ...)` and call
  `container.syncEngine.syncNow()`. Android will also need the `INTERNET`
  permission in `androidApp/src/main/AndroidManifest.xml`.

The database moved from schema 1 to 2 (an automatic migration adds the new
columns and tables). Existing Android installs keep their data.
