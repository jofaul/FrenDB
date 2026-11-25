# FrenDB-App
An App I want to make for fun, for the FrenDB project we never really got started :)

FrenDB keeps track of who you know and where you met them. It is fully
**offline**: all data lives in a local database on the device, the app has no
network permission and never talks to a server.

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

## Building
Open the project in Android Studio, or run

```
./gradlew :app:assembleDebug        # APK in app/build/outputs/apk/debug
./gradlew :app:testDebugUnitTest    # unit + Robolectric UI tests
```

`AppFlowTest` drives the real app on Robolectric and writes screenshots of each
step to `app/build/screenshots`.
