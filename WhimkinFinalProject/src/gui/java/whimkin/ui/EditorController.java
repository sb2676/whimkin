package whimkin.ui;

import java.util.*;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import javafx.application.Platform;
import whimkin.app.BackendExecutor;
import whimkin.app.WhimkinApplication;
import whimkin.model.*;
import whimkin.dto.*;
import whimkin.exception.ConflictException;
import org.bson.types.ObjectId;

/** The GUI's single entry point for backend calls, including application open/close. */
public final class EditorController implements AutoCloseable {
    private final BackendExecutor backend = new BackendExecutor(Platform::runLater);
    public final EditorViewModel vm;
    private WhimkinApplication app;
    private boolean closed;
    private boolean polling;
    public Consumer<String> message = ignored -> { };
    public Consumer<String> rejection = text -> message.accept(text);
    public Consumer<String> explainResult = ignored -> { };

    /**
     * Creates a controller with an ordered backend worker.
     */
    public EditorController() { this(new EditorViewModel()); }
    /**
     * Creates a controller with an ordered backend worker.
     *
     * @param vm view model shared by the editor and controller
     */
    public EditorController(EditorViewModel vm) { this.vm = vm; }

    /**
     * Opens the application and loads the Grove Hall on the backend worker.
     */
    public void connect() {
        if (vm.busy.get()) return;
        vm.busy.set(true); vm.startupError.set(""); vm.activity.set("Connecting to MongoDB and Redis...");
        submit(() -> {
            if (app == null) app = WhimkinApplication.open();
            return readCards();
        }, cards -> {
            if (closed) return;
            vm.cards.setAll(cards); vm.connected.set(true); vm.busy.set(false); vm.activity.set("Your groves are ready");
        }, failure -> {
            if (closed) return;
            vm.busy.set(false); vm.startupError.set(text(failure));
        });
    }

    /**
     * Loads the saved grove summaries and their editing status.
     *
     * @return the grove cards displayed in the hall
     */
    private List<EditorViewModel.Card> readCards() {
        List<EditorViewModel.Card> cards = new ArrayList<>();
        for (Grove g : app.groves().listGroves()) {
            cards.add(new EditorViewModel.Card(app.groves().getState(g.id()), app.queries().statistics(g.id()),
                    app.groves().isRecovering(g.id())));
        }
        return cards;
    }
    /**
     * Reads grove data, statistics, and Redis status for one editor snapshot.
     *
     * @param id MongoDB identifier of the requested record
     * @return the read snapshot
     */
    private EditorViewModel.Snapshot readSnapshot(ObjectId id) {
        GroveState state = app.groves().getState(id);
        var stats = app.queries().statistics(id);
        Optional<UndoEntry> undo = Optional.empty(); String warning = "";
        try { undo = app.houses().peekUndo(id); } catch (RuntimeException e) { warning = text(e); }
        GroveInspection inspection = null;
        try { inspection = app.inspection().inspect(id); } catch (RuntimeException e) { warning = text(e); }
        return new EditorViewModel.Snapshot(state, stats, app.groves().isRecovering(id), undo, inspection, warning);
    }
    /**
     * Editor snapshot paired with the creature IDs matching the active filters.
     *
     * @param snapshot loaded editor snapshot
     * @param matches creature IDs that match the filters
     */
    private record Loaded(EditorViewModel.Snapshot snapshot, Set<ObjectId> matches) { }
    /**
     * Loads the editor snapshot and evaluates its search and filter selections.
     *
     * @param id MongoDB identifier of the requested record
     * @param prefix literal, case-sensitive name prefix
     * @param type spirit type to query or display
     * @param unassigned whether to show only creatures without a home
     * @return the snapshot and matching creature IDs
     */
    private Loaded load(ObjectId id, String prefix, SpiritType type, boolean unassigned) {
        var snapshot = readSnapshot(id);
        return new Loaded(snapshot, matching(id, prefix, type, unassigned, snapshot.state()));
    }
    /**
     * Intersects creature IDs across the active name, type, and residency filters.
     *
     * @param id MongoDB identifier of the requested record
     * @param prefix literal, case-sensitive name prefix
     * @param type spirit type to query or display
     * @param unassigned whether to show only creatures without a home
     * @param state grove state to read or render
     * @return the IDs of creatures matching all active filters
     */
    private Set<ObjectId> matching(ObjectId id, String prefix, SpiritType type, boolean unassigned, GroveState state) {
        Set<ObjectId> ids = new HashSet<>(); state.creatures().forEach(c -> ids.add(c.id()));
        if (!prefix.isEmpty()) ids.retainAll(ids(app.queries().searchByNamePrefix(id, prefix)));
        if (type != null) ids.retainAll(ids(app.queries().filterBySpiritType(id, type)));
        if (unassigned) ids.retainAll(ids(app.queries().unassignedCreatures(id)));
        return Set.copyOf(ids);
    }
    /**
     * Collects the IDs of the given creatures.
     *
     * @param creatures creature records or repository
     * @return a set containing the creature IDs
     */
    private Set<ObjectId> ids(List<Creature> creatures) {
        Set<ObjectId> ids = new HashSet<>(); creatures.forEach(c -> ids.add(c.id())); return ids;
    }
    /**
     * Publishes a loaded snapshot and clears a selection whose object disappeared.
     *
     * @param loaded grove snapshot and matching creature IDs
     */
    private void apply(Loaded loaded) {
        vm.matches.set(loaded.matches()); vm.inspection.set(loaded.snapshot().inspection()); vm.snapshot.set(loaded.snapshot());
        if (vm.selection.get() != null && vm.position(vm.selection.get()) == null) vm.selection.set(null);
        vm.busy.set(false); vm.activity.set("All changes saved · " + loaded.snapshot().state().grove().name());
        if (!loaded.snapshot().warning().isEmpty()) message.accept(loaded.snapshot().warning());
    }
    /**
     * Loads a grove into the editor and resets its search and selection.
     *
     * @param id MongoDB identifier of the requested record
     */
    public void openGrove(ObjectId id) {
        if (vm.busy.get()) return;
        vm.prefix = ""; vm.type = null; vm.unassignedOnly = false; vm.selection.set(null);
        vm.busy.set(true); vm.activity.set("Loading grove...");
        submit(() -> load(id, "", null, false), loaded -> {
            if (closed) return;
            apply(loaded); vm.inEditor.set(true);
        }, this::finishFailure);
    }
    /**
     * Reloads the Grove Hall and exits the current editor.
     */
    public void hall() {
        if (vm.busy.get()) return;
        vm.busy.set(true);
        submit(this::readCards, cards -> {
            if (closed) return;
            vm.cards.setAll(cards); vm.inEditor.set(false); vm.selection.set(null); vm.busy.set(false);
        }, this::finishFailure);
    }
    /**
     * Requests a fresh snapshot of the open grove when the editor is idle.
     */
    public void refresh() {
        if (vm.busy.get() || vm.state() == null) return;
        vm.busy.set(true); refreshCurrent();
    }
    /**
     * Reloads the open grove using the current filters.
     */
    private void refreshCurrent() {
        ObjectId id = vm.groveId(); String prefix = vm.prefix; SpiritType type = vm.type; boolean unassigned = vm.unassignedOnly;
        submit(() -> load(id, prefix, type, unassigned), loaded -> { if (!closed) apply(loaded); }, failure -> {
            if (closed) return;
            finishFailure(failure);
            if (failure instanceof whimkin.exception.NotFoundException) hall();
        });
    }
    /**
     * Applies updated filter choices to the open grove on the backend worker.
     *
     * @param prefix literal, case-sensitive name prefix
     * @param type spirit type to query or display
     * @param unassigned whether to show only creatures without a home
     */
    public void filter(String prefix, SpiritType type, boolean unassigned) {
        vm.prefix = prefix; vm.type = type; vm.unassignedOnly = unassigned;
        if (vm.busy.get() || vm.state() == null) return;
        vm.busy.set(true); ObjectId id = vm.groveId(); GroveState state = vm.state();
        submit(() -> matching(id, prefix, type, unassigned, state), matches -> {
            if (closed) return;
            vm.matches.set(matches); vm.busy.set(false);
        }, this::finishFailure);
    }
    /**
     * Runs an editor write, reports its outcome, and refreshes the state after success or failure.
     *
     * @param action action to run or display
     * @param steps expected database operations shown in the log
     * @param operation backend work to perform
     */
    private void mutate(String action, String steps, Callable<ObjectId> operation) {
        if (!vm.writable()) return;
        vm.fieldError.set("");
        vm.busy.set(true); vm.activity.set(action + "...");
        submit(operation, selection -> {
            if (closed) return;
            vm.lastWrite.set(action); vm.addLog(action + " · saved", steps);
            if (selection != null) vm.selection.set(selection);
            refreshCurrent();
        }, failure -> {
            if (closed) return;
            vm.addLog(action + " · rejected: " + text(failure), steps); rejection.accept(text(failure));
            if(failure instanceof whimkin.exception.ValidationException)vm.fieldError.set(text(failure));
            if(failure instanceof whimkin.exception.ConsistencyException){
                var previous=vm.snapshot.get();vm.snapshot.set(new EditorViewModel.Snapshot(previous.state(),previous.stats(),true,previous.undo(),previous.inspection(),text(failure)));
            }
            refreshCurrent();
        });
    }
    /**
     * Creates a grove and opens it after the backend confirms the write.
     *
     * @param name name to display, validate, or save
     * @param width grove width in tiles
     * @param height grove height in tiles
     */
    public void createGrove(String name, int width, int height) {
        if (vm.busy.get()) return;
        vm.busy.set(true);
        submit(() -> app.groves().createGrove(name, width, height), grove -> {
            if (closed) return;
            vm.busy.set(false); openGrove(grove.id());
        }, this::finishFailure);
    }
    /**
     * Loads the sample groves and refreshes the Grove Hall.
     */
    public void seed() {
        hallAction("Load sample groves", () -> { app.seed().seed(); return null; });
    }
    /**
     * Renames a grove through the editor or Grove Hall workflow.
     *
     * @param id MongoDB identifier of the requested record
     * @param name name to display, validate, or save
     */
    public void renameGrove(ObjectId id, String name) {
        if (vm.inEditor.get()) mutate("Rename grove", "MongoDB update → cache DEL", () -> { app.groves().renameGrove(id, name); return null; });
        else hallAction("Rename grove", () -> { app.groves().renameGrove(id, name); return null; });
    }
    /**
     * Requests deletion of a grove and refreshes the Grove Hall.
     *
     * @param id MongoDB identifier of the requested record
     */
    public void deleteGrove(ObjectId id) {
        hallAction("Delete grove", () -> { app.groves().deleteGrove(id); return null; });
    }
    /**
     * Runs a Grove Hall action and refreshes the list of cards.
     *
     * @param action action to run or display
     * @param operation backend work to perform
     */
    private void hallAction(String action, Callable<?> operation) {
        if (vm.busy.get()) return;
        vm.busy.set(true);
        submit(() -> { operation.call(); return readCards(); }, cards -> {
            if (closed) return;
            vm.cards.setAll(cards); vm.busy.set(false); vm.addLog(action + " · done", ""); message.accept(action + " complete");
        }, failure -> {
            if (closed) return;
            finishFailure(failure); hall();
        });
    }
    /**
     * Places a new Whimkin and selects it after the write succeeds.
     *
     * @param name name to display, validate, or save
     * @param type spirit type to query or display
     * @param appearance body color and shape
     * @param tile zero-based tile coordinates
     */
    public void placeCreature(String name, SpiritType type, Appearance appearance, Position tile) {
        ObjectId id = vm.groveId();
        mutate("Place " + name, "Redis HSETNX → MongoDB insert → cache DEL", () -> app.creatures().placeCreature(id, name, type, appearance, tile).id());
    }
    /**
     * Places a new cottage and selects it after the write succeeds.
     *
     * @param name name to display, validate, or save
     * @param tile zero-based tile coordinates
     */
    public void placeHouse(String name, Position tile) {
        ObjectId id = vm.groveId();
        mutate("Place " + name, "Redis HSETNX → MongoDB insert → replace undo → cache DEL", () -> app.houses().placeHouse(id, name, tile).id());
    }
    /**
     * Moves a selected object through the appropriate service and reports placement conflicts.
     *
     * @param object Whimkin or cottage identifier
     * @param tile zero-based tile coordinates
     */
    public void move(ObjectId object, Position tile) {
        ObjectId id = vm.groveId();
        boolean creature = vm.creature(object) != null;
        boolean movingOntoCottage = creature && vm.state().houses().stream().anyMatch(h -> h.position().equals(tile));
        mutate("Move to " + EditorViewModel.tile(tile), "HSETNX destination → MongoDB update → HDEL origin → cache DEL", () -> {
            try {
                if (creature) app.creatures().moveCreature(id, object, tile);
                else app.houses().moveHouse(id, object, tile);
                return object;
            } catch (ConflictException failure) {
                if (movingOntoCottage) {
                    throw new ConflictException(failure.getMessage()
                            + " Select the cottage and use Assign resident in the Inspector.", failure);
                }
                throw failure;
            }
        });
    }
    /**
     * Saves the selected Whimkin's name, spirit type, and appearance.
     *
     * @param object Whimkin or cottage identifier
     * @param name name to display, validate, or save
     * @param type spirit type to query or display
     * @param appearance body color and shape
     */
    public void editCreature(ObjectId object, String name, SpiritType type, Appearance appearance) {
        ObjectId id = vm.groveId();
        mutate("Edit " + name, "MongoDB update → cache DEL", () -> app.creatures().editCreature(id, object, name, type, appearance).id());
    }
    /**
     * Updates a cottage name in the open grove.
     *
     * @param object Whimkin or cottage identifier
     * @param name name to display, validate, or save
     */
    public void renameHouse(ObjectId object, String name) {
        ObjectId id = vm.groveId();
        mutate("Rename " + name, "MongoDB update → cache DEL", () -> app.houses().renameHouse(id, object, name).id());
    }
    /**
     * Removes the indicated Whimkin or cottage from the open grove.
     *
     * @param object Whimkin or cottage identifier
     */
    public void remove(ObjectId object) {
        ObjectId id = vm.groveId(); boolean creature = vm.creature(object) != null;
        mutate("Remove " + (creature ? "Whimkin" : "house"), "MongoDB delete → HDEL tile → cache DEL", () -> {
            if (creature) app.creatures().removeCreature(id, object); else app.houses().removeHouse(id, object);
            return null;
        });
    }
    /**
     * Assigns a Whimkin to a cottage and selects the cottage on success.
     *
     * @param house cottage ID to use for the assignment
     * @param creature creature ID to use for the assignment
     */
    public void assign(ObjectId house, ObjectId creature) {
        ObjectId id = vm.groveId();
        mutate("Assign resident", "Validate same grove / capacity / home → MongoDB update → cache DEL", () -> {
            app.houses().assignResident(id, house, creature); return house;
        });
    }
    /**
     * Clears a Whimkin's residency in the specified cottage.
     *
     * @param house cottage ID to use for the assignment
     * @param creature creature ID to use for the assignment
     */
    public void unassign(ObjectId house, ObjectId creature) {
        ObjectId id = vm.groveId();
        mutate("Unassign resident", "MongoDB resident update → cache DEL", () -> { app.houses().unassignResident(id, house, creature); return null; });
    }
    /**
     * Reverses the latest cottage placement when the editor snapshot permits undo.
     */
    public void undo() {
        if (!vm.undoEnabled()) return;
        ObjectId id = vm.groveId();
        mutate("Undo Last Placement", "Check undo → MongoDB delete empty house → HDEL tile → clear undo → cache DEL", () -> {
            app.houses().undoLastPlacement(id); return null;
        });
    }
    /**
     * Rebuilds Redis data for a grove and refreshes its displayed state.
     *
     * @param id MongoDB identifier of the requested record
     */
    public void recover(ObjectId id) {
        if (!vm.inEditor.get()) { hallAction("Rebuild Redis Grid", () -> { app.recovery().recover(id); return null; }); return; }
        if (vm.busy.get()) return;
        vm.busy.set(true); vm.activity.set("Rebuilding Redis from MongoDB...");
        submit(() -> { app.recovery().recover(id); return null; }, ignored -> {
            if (closed) return;
            vm.addLog("Recovery complete", "Validate MongoDB → rebuild Redis grid → verify owners → clear stale undo / cache"); refreshCurrent();
        }, failure -> { if (!closed) { message.accept(text(failure)); refreshCurrent(); } });
    }
    /**
     * Runs the scoped Redis grid-loss demonstration for the open grove.
     */
    public void simulateLoss() {
        ObjectId id = vm.groveId();
        mutate("Simulate Redis loss", "DEL grid:" + id.toHexString() + " only; block edits until recovery", () -> {
            app.inspection().simulateRedisLoss(id); return null;
        });
    }
    /**
     * Refreshes the raw Redis inspection while the open editor is idle.
     */
    public void pollInspection() {
        if (closed || polling || vm.busy.get() || !vm.inEditor.get() || vm.state() == null) return;
        polling = true; ObjectId id = vm.groveId();
        submit(() -> app.inspection().inspect(id), inspection -> {
            polling = false;
            if (!closed && vm.inEditor.get() && id.equals(vm.groveId())) vm.inspection.set(inspection);
        }, failure -> {
            polling = false;
            if (!closed && vm.inEditor.get() && id.equals(vm.groveId())) vm.inspection.set(null);
        });
    }
    /**
     * Loads MongoDB execution statistics for the current search and type inputs.
     */
    public void explain() {
        if (vm.busy.get()) return;
        ObjectId id = vm.groveId(); String prefix = vm.prefix; SpiritType type = vm.type == null ? SpiritType.FIRE : vm.type;
        vm.busy.set(true);
        submit(() -> app.queries().explainIndexedQueries(id, prefix, type).toJson(
                org.bson.json.JsonWriterSettings.builder().indent(true).build()), json -> {
            if (!closed) { vm.busy.set(false); explainResult.accept(json); }
        }, this::finishFailure);
    }
    /**
     * Clears the busy flag and reports an error for an unfinished action.
     *
     * @param failure failure reported by the backend
     */
    private void finishFailure(Throwable failure) {
        if (closed) return;
        vm.busy.set(false); vm.activity.set("Action could not finish"); rejection.accept(text(failure));
    }
    /**
     * Formats a failure for display, using the exception type if no message is available.
     *
     * @param e keyboard event or exception to handle
     * @return the formatted text
     */
    private static String text(Throwable e) { return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(); }

    /**
     * Queues a backend operation and dispatches its result on the JavaFX thread.
     *
     * @param <T> type of the result returned by the operation
     * @param operation backend work to perform
     * @param success handler for a successful result
     * @param failure handler for a failed result
     */
    public <T> void submit(Callable<T> operation, Consumer<T> success, Consumer<Throwable> failure) {
        backend.submit(operation, success, failure);
    }

    /**
     * Queues cleanup after work already accepted by the backend.
     *
     * @param cleanup cleanup to run after accepted work
     */
    public void shutdown(Runnable cleanup) {
        backend.shutdown(cleanup);
    }

    /**
     * Closes the controller and queues the database clients for cleanup.
     */
    @Override
    public void close() {
        closed = true;
        backend.shutdown(() -> { if (app != null) app.close(); });
    }
}
