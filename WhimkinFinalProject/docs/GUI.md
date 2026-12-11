# Whimkin GUI: setup and manual testing

The JavaFX desktop editor implements the Grove Hall, meadow grid, Whimkin and house creators, inspector, residents, search, statistics, house-placement undo, recovery, and Under the Hood panel. It uses the same services and database configuration as the CLI. Keep one application writer running at a time: close the CLI before opening the GUI.

## 1. Prerequisites

- JDK 25. A JRE or JDK 17/21 is insufficient.
- Maven 3.9 or later.
- Docker Desktop running with Linux containers, or your own running MongoDB and Redis servers.
- A desktop session and a screen large enough for a 1280 by 760 window. The side panels scroll independently.
- Internet access for the first Maven dependency download. The font and all artwork are bundled; runtime use does not fetch remote assets.

## 2. Open PowerShell in this project

```powershell
Set-Location 'C:\Users\bebko\Desktop\Uni\ContemporaryDatabases\whimkin\WhimkinFinalProject'
```

Set the Java installation for this terminal. This machine currently has JDK 25 at the following path; change it if your installation differs:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-25.0.5.1'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
java --version
mvn --version
```

Both version commands must report Java 25. Setting only `Path` is insufficient if `JAVA_HOME` still points at JDK 17. These changes apply to the current terminal; repeat them when opening a new terminal.

## 3. Start the databases

If you previously set test configuration in this PowerShell terminal, clear it first:

```powershell
Remove-Item Env:MONGODB_URI, Env:MONGODB_DATABASE, Env:REDIS_URI, Env:CACHE_TTL_SECONDS -ErrorAction SilentlyContinue
Remove-Item Env:MONGODB_PORT, Env:REDIS_PORT, Env:WHIMKIN_LIVE_TESTS, Env:WHIMKIN_GUI_LIVE_TESTS -ErrorAction SilentlyContinue
```

Then start the normal application databases with the default ports:

```powershell
docker compose up -d --wait
docker compose ps
```

Both services should be healthy. The normal application defaults are:

| Setting | Default |
| --- | --- |
| `MONGODB_URI` | `mongodb://localhost:27017` |
| `MONGODB_DATABASE` | `whimkin` |
| `REDIS_URI` | `redis://localhost:6379/0` |
| `CACHE_TTL_SECONDS` | `30` |

If you have existing standalone servers, skip Compose and set the matching URIs. If you prefer to experiment without using your regular data, use the isolated setup in section 7 instead.

## 4. Build and launch

Close any running Whimkin window before a clean build. Then run:

```powershell
mvn -Pgui clean verify
mvn -Pgui javafx:run
```

The `gui` profile is required for every GUI build/run command. Maven downloads JavaFX; you do not need a separate JavaFX SDK. The first command builds the application and runs offline checks. The live backend and GUI workflow tests are opt-in and are skipped by default.

The app first connects to both databases and rebuilds saved groves' derived Redis grids. It then opens the Grove Hall. A connection failure shows the service error with **Retry** and **Quit**. Start/fix the databases and click Retry.

On later launches, `mvn -Pgui javafx:run` is sufficient. The Maven process stays attached to the terminal until the window closes.

An alternative packaged launch is:

```powershell
mvn -Pgui package dependency:copy-dependencies "-DincludeScope=runtime"
java --enable-native-access=ALL-UNNAMED -cp "target/whimkin-0.1.0-SNAPSHOT.jar;target/dependency/*" whimkin.ui.WhimkinLauncher
```

The JAR is thin and requires the dependency directory. On Linux/macOS, replace the classpath semicolon with a colon. The classpath launch may print JavaFX's unnamed-module warning; Maven's launcher uses the module path. The existing SLF4J no-provider warning does not prevent startup.

## 5. First tour

1. In the Grove Hall, click **Load sample groves** once. It creates Fern, Mist, and Ember Grove, each with four Whimkins and three houses. Seeding never overwrites existing records; a second attempt reports that the sample IDs already exist.
2. Open **Fern Grove**. The creator is on the left, the meadow is in the center, and the inspector is on the right. **Under the Hood** is a collapsible section at the bottom of the right column; click its heading to reveal database status and demo tools. It starts closed to give the inspector more room.
3. Use **+ New grove** in the Hall to make your own grove. The dimensions are 1–50 on each axis and stay fixed after creation. Names contain 1–40 characters.
4. Change the Whimkin name, spirit, body color, and body shape. The preview updates immediately. Spirit type changes the badge, independently of the body color.
5. Drag the preview onto an empty tile, or use **Place on tile…** and enter zero-based X/Y coordinates. Create a house the same way using its token or **Place house on tile…**.
6. Click an object or a Whimkin list row to inspect it. Save Whimkin edits, rename a house, or remove an object with confirmation. Click an empty tile or press Escape for the grove dashboard.
7. Drag objects between tiles. Select a cottage to open its Residents section. Drag a Whimkin from the grid or list onto a resident slot, or choose it from the resident dropdown and click **Assign resident**. Use **×** to unassign it.

## 6. Manual acceptance checklist

Use a new 6 by 5 grove for editing tests. The sample-specific query checks below assume Fern Grove has not been edited.

| Check | Actions | Expected result |
| --- | --- | --- |
| Creature CRUD | Create a Whimkin at `(0,0)`; select it; change name, spirit, shape, and custom color; Save | Preview and saved object agree; editor remains usable after saving |
| House CRUD | Place a named house at `(0,2)`; rename it in the inspector; move it | One house occupies its new tile; the old tile is available |
| Collision | Drag a Whimkin onto an occupied house tile | The occupied-tile message directs you to Assign resident in the Inspector. The Whimkin stays on its original tile |
| Bounds | Use Place on tile with X equal to the grove width, or Y equal to its height | Service reports an out-of-bounds tile; nothing is placed |
| Required fields | Try an empty/whitespace name or a name longer than 40 characters | Backend validation message appears; saved objects remain valid |
| Residents | Create three Whimkins and one empty house; assign two; then attempt a third | Two lanterns light; third assignment is rejected; all creatures keep their own tiles |
| Existing home | Try assigning a housed Whimkin to a second house | Rejected until you unassign it from its current house |
| Full-slot drag | With a full house selected, drag a third Whimkin onto either filled slot | The attempt still reaches the service and is rejected |
| Resident cleanup | Remove a housed Whimkin | It disappears from the grid and the house's resident list |
| House removal | Remove an occupied house | The confirmation explains that deletion is permanent. After confirming, the creatures remain on their tiles and become unassigned |
| Undo | Place empty house A, then empty house B; click **Undo Last Placement** | Only B disappears. No older history is restored |
| Undo eligibility | Place a house and assign a resident, or move that house | **Undo Last Placement** is disabled. Unassigning the residents makes the cottage eligible again if it is still on its placement tile |
| Prefix search | In untouched Fern Grove search `Em` | Only Ember remains in the Whimkins list in the right panel; other creatures are dimmed |
| Literal prefix | Search `.*` | It is treated as literal text, not a wildcard |
| Combined filters | Clear search, choose Fire, then toggle Unassigned only | Filters intersect. In untouched Fern Grove, Ember is Fire and housed, so the combination has no matches |
| Unassigned filter | Clear spirit/search; enable Unassigned only in Fern Grove | Zephyr is the only result |
| Inspector overview | Clear selection | Grove name, a selection hint, and cottage shortcuts; no grove statistics or count bars |
| Cache expiry | Keep the editor open without editing or Refresh; watch Under the Hood for at least 31 seconds | The real TTL decreases, then says Missing / expired. Polling does not refill the state cache |
| Cache refresh | Edit an object after expiry or click Refresh | State is fetched again and the TTL resets to approximately 30 seconds; log labels service sequences as Expected steps |
| Redis reconstruction | Click Simulate Redis loss, confirm, then **Rebuild Redis Grid** | Only the current grid key is deleted; the read-only banner appears; MongoDB objects remain visible; recovery rebuilds exact ownership and restores editing |
| Read-only queries | Search/filter before recovering the simulated loss | Queries and browsing still work; mutation controls and dragging stay disabled |
| Explain indexes | Set a prefix and spirit filter, then Explain indexes | A selectable, copyable executionStats JSON dialog opens. With All spirits, the type explanation uses Fire |
| Raw data | Click Raw values | Actual grid fields, undo JSON, cached JSON, Redis TTL, and local flags appear. Missing and expired keys are not presented as cache hits |
| Restart persistence | Create/edit objects, close the window, launch again, reopen the grove | Names, positions, appearance, and resident assignments persist; startup rebuilds Redis |
| Grove lifecycle | In the Hall, rename a test grove using its menu, then delete it | Name persists; Delete names the grove and object counts and requires confirmation |
| Large grid | Create a 50 by 50 grove; zoom and scroll | Tiles stay usable at the 24-pixel minimum; scrollbars expose the whole grid |

The log records the last twenty action results. Its step descriptions are expected service sequences, not a Redis/MongoDB trace. Under the Hood's grid comparison checks exact field ownership, including extra fields, rather than only comparing counts. A missing grid for a genuinely empty grove is valid.

### Keyboard routes

| Keys/control | Action |
| --- | --- |
| Tab / Shift+Tab | Traverse controls; the focused control has a blue border |
| Arrow keys while the grid has focus | Move the tile cursor |
| Enter in the grid | Select the object under the cursor |
| Alt+arrows in the grid | Move the selected object one tile through the same move service |
| Delete outside a text field | Confirm removal of the selected object |
| Escape | Cancel a native drag or clear selection |
| Ctrl+Z outside a text field | Use **Undo Last Placement** when its button is enabled |
| Place on tile / Place house on tile | Create using coordinate dialogs without dragging |
| Resident dropdown + Assign resident | Assign without dragging |
| Ctrl+mouse wheel / zoom slider / Fit | Adjust tile size or fit the grove |

## 7. Isolated sandbox for your own tests

This uses ports 27018/6380, a separate Compose project and MongoDB volume, a named test database, and Redis database 0. Choose other available ports if those are occupied. Use this configuration consistently in the same terminal:

```powershell
$env:MONGODB_PORT = '27018'
$env:REDIS_PORT = '6380'
docker compose -p whimkin-gui-sandbox up -d --wait
$env:MONGODB_URI = 'mongodb://127.0.0.1:27018'
$env:MONGODB_DATABASE = 'whimkin_gui_sandbox'
$env:REDIS_URI = 'redis://127.0.0.1:6380/0'
mvn -Pgui javafx:run
```

Close the app, then stop only that sandbox:

```powershell
docker compose -p whimkin-gui-sandbox down
```

The volume retains its MongoDB data for the next run. Do not add `-v` if you want to keep those groves. Use the same Compose project name when starting it again.

## 8. Automated verification

Offline GUI compilation and model/service/view-model checks:

```powershell
mvn -Pgui clean verify
```

JavaFX thread handoff check without databases or a visible window:

```powershell
mvn -Pgui javafx:run "-Djavafx.args=--check-runtime"
```

Expected output includes `backend=whimkin-backend; callbackOnFx=true`.

For the complete live regression, close the app and use a separate sandbox. The MongoDB database must be empty and end in `_test`. Use a Redis database separate from manual sample groves because those have fixed IDs:

```powershell
$env:MONGODB_PORT = '27018'
$env:REDIS_PORT = '6380'
docker compose -p whimkin-gui-sandbox up -d --wait
$env:MONGODB_URI = 'mongodb://127.0.0.1:27018'
$env:MONGODB_DATABASE = 'whimkin_gui_regression_test'
$env:REDIS_URI = 'redis://127.0.0.1:6380/3'
$env:WHIMKIN_LIVE_TESTS = 'true'
$env:WHIMKIN_GUI_LIVE_TESTS = 'true'
mvn -Pgui clean verify
```

The GUI live test opens a real JavaFX window and uses its forms, keyboard events, and controller against real services. It checks placement, collision, editing, residency capacity, undo, prefix search, recovery, and cleanup. Screenshots and a workflow transcript are written to `target/gui-evidence`. Existing backend live tests verify child-JVM restarts, persisted data, cache behavior, and query plans. Failed live tests may leave only their own records for inspection. Use a fresh test database name before rerunning a failed scenario.

To run only the GUI workflow, retain the isolated configuration and use `mvn -Pgui test "-Dtest=GuiFlowTest"`. Clear both live-test environment flags before returning to ordinary offline builds.

## 9. Troubleshooting and shutdown

| Symptom | Fix |
| --- | --- |
| `release version 25 not supported` | Set `JAVA_HOME` and Path as in section 2; verify Maven reports Java 25 |
| Docker pipe/daemon error | Start Docker Desktop and wait for its Linux engine |
| Port already allocated | Use alternate Compose ports and matching app URIs; do not stop unrelated containers |
| Could not reach MongoDB/Redis | Check `docker compose ps`, selected ports and terminal environment; Retry in the failure card |
| GUI classes missing / launcher not found | Include `-Pgui`; run `mvn -Pgui compile` |
| Old GUI after editing source | Close the running app and relaunch after compiling; a JVM can keep old classes in memory |
| Clean cannot delete a file | Close all Whimkin windows/processes launched from this build and retry |
| Sample IDs already exist | Open the existing samples. Seed intentionally does not replace them |
| Needs recovery / editing disabled | Choose **Rebuild Redis Grid** in the Hall menu, banner, or Under the Hood. The action rebuilds tile occupancy from the saved grove. If it fails, editing stays paused and MongoDB remains readable |
| No search results | Prefix search is case-sensitive and intersects spirit and unassigned filters |
| Long forms/lists are cut off | Scroll the left rail or inspector independently; collapse Under the Hood to give the inspector more room |

Close the window to queue client cleanup after accepted backend work. To stop the normal database project while retaining saved groves, run `docker compose down`. To reduce motion, launch the packaged variant with `java -Dwhimkin.reduceMotion=true ...` using the rest of the packaged command above.
