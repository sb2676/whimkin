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

    public EditorController() { this(new EditorViewModel()); }
    public EditorController(EditorViewModel vm) { this.vm = vm; }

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

    private List<EditorViewModel.Card> readCards() {
        List<EditorViewModel.Card> cards = new ArrayList<>();
        for (Grove g : app.groves().listGroves()) {
            cards.add(new EditorViewModel.Card(app.groves().getState(g.id()), app.queries().statistics(g.id()),
                    app.groves().isRecovering(g.id())));
        }
        return cards;
    }
    private EditorViewModel.Snapshot readSnapshot(ObjectId id) {
        GroveState state = app.groves().getState(id);
        var stats = app.queries().statistics(id);
        Optional<UndoEntry> undo = Optional.empty(); String warning = "";
        try { undo = app.houses().peekUndo(id); } catch (RuntimeException e) { warning = text(e); }
        GroveInspection inspection = null;
        try { inspection = app.inspection().inspect(id); } catch (RuntimeException e) { warning = text(e); }
        return new EditorViewModel.Snapshot(state, stats, app.groves().isRecovering(id), undo, inspection, warning);
    }
    private record Loaded(EditorViewModel.Snapshot snapshot, Set<ObjectId> matches) { }
    private Loaded load(ObjectId id, String prefix, SpiritType type, boolean unassigned) {
        var snapshot = readSnapshot(id);
        return new Loaded(snapshot, matching(id, prefix, type, unassigned, snapshot.state()));
    }
    private Set<ObjectId> matching(ObjectId id, String prefix, SpiritType type, boolean unassigned, GroveState state) {
        Set<ObjectId> ids = new HashSet<>(); state.creatures().forEach(c -> ids.add(c.id()));
        if (!prefix.isEmpty()) ids.retainAll(ids(app.queries().searchByNamePrefix(id, prefix)));
        if (type != null) ids.retainAll(ids(app.queries().filterBySpiritType(id, type)));
        if (unassigned) ids.retainAll(ids(app.queries().unassignedCreatures(id)));
        return Set.copyOf(ids);
    }
    private Set<ObjectId> ids(List<Creature> creatures) {
        Set<ObjectId> ids = new HashSet<>(); creatures.forEach(c -> ids.add(c.id())); return ids;
    }
    private void apply(Loaded loaded) {
        vm.matches.set(loaded.matches()); vm.inspection.set(loaded.snapshot().inspection()); vm.snapshot.set(loaded.snapshot());
        if (vm.selection.get() != null && vm.position(vm.selection.get()) == null) vm.selection.set(null);
        vm.busy.set(false); vm.activity.set("All changes saved · " + loaded.snapshot().state().grove().name());
        if (!loaded.snapshot().warning().isEmpty()) message.accept(loaded.snapshot().warning());
    }
    public void openGrove(ObjectId id) {
        if (vm.busy.get()) return;
        vm.prefix = ""; vm.type = null; vm.unassignedOnly = false; vm.selection.set(null);
        vm.busy.set(true); vm.activity.set("Loading grove...");
        submit(() -> load(id, "", null, false), loaded -> {
            if (closed) return;
            apply(loaded); vm.inEditor.set(true);
        }, this::finishFailure);
    }
    public void hall() {
        if (vm.busy.get()) return;
        vm.busy.set(true);
        submit(this::readCards, cards -> {
            if (closed) return;
            vm.cards.setAll(cards); vm.inEditor.set(false); vm.selection.set(null); vm.busy.set(false);
        }, this::finishFailure);
    }
    public void refresh() {
        if (vm.busy.get() || vm.state() == null) return;
        vm.busy.set(true); refreshCurrent();
    }
    private void refreshCurrent() {
        ObjectId id = vm.groveId(); String prefix = vm.prefix; SpiritType type = vm.type; boolean unassigned = vm.unassignedOnly;
        submit(() -> load(id, prefix, type, unassigned), loaded -> { if (!closed) apply(loaded); }, failure -> {
            if (closed) return;
            finishFailure(failure);
            if (failure instanceof whimkin.exception.NotFoundException) hall();
        });
    }
    public void filter(String prefix, SpiritType type, boolean unassigned) {
        vm.prefix = prefix; vm.type = type; vm.unassignedOnly = unassigned;
        if (vm.busy.get() || vm.state() == null) return;
        vm.busy.set(true); ObjectId id = vm.groveId(); GroveState state = vm.state();
        submit(() -> matching(id, prefix, type, unassigned, state), matches -> {
            if (closed) return;
            vm.matches.set(matches); vm.busy.set(false);
        }, this::finishFailure);
    }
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
    public void createGrove(String name, int width, int height) {
        if (vm.busy.get()) return;
        vm.busy.set(true);
        submit(() -> app.groves().createGrove(name, width, height), grove -> {
            if (closed) return;
            vm.busy.set(false); openGrove(grove.id());
        }, this::finishFailure);
    }
    public void seed() {
        hallAction("Load sample groves", () -> { app.seed().seed(); return null; });
    }
    public void renameGrove(ObjectId id, String name) {
        if (vm.inEditor.get()) mutate("Rename grove", "MongoDB update → cache DEL", () -> { app.groves().renameGrove(id, name); return null; });
        else hallAction("Rename grove", () -> { app.groves().renameGrove(id, name); return null; });
    }
    public void deleteGrove(ObjectId id) {
        hallAction("Delete grove", () -> { app.groves().deleteGrove(id); return null; });
    }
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
    public void placeCreature(String name, SpiritType type, Appearance appearance, Position tile) {
        ObjectId id = vm.groveId();
        mutate("Place " + name, "Redis HSETNX → MongoDB insert → cache DEL", () -> app.creatures().placeCreature(id, name, type, appearance, tile).id());
    }
    public void placeHouse(String name, Position tile) {
        ObjectId id = vm.groveId();
        mutate("Place " + name, "Redis HSETNX → MongoDB insert → replace undo → cache DEL", () -> app.houses().placeHouse(id, name, tile).id());
    }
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
    public void editCreature(ObjectId object, String name, SpiritType type, Appearance appearance) {
        ObjectId id = vm.groveId();
        mutate("Edit " + name, "MongoDB update → cache DEL", () -> app.creatures().editCreature(id, object, name, type, appearance).id());
    }
    public void renameHouse(ObjectId object, String name) {
        ObjectId id = vm.groveId();
        mutate("Rename " + name, "MongoDB update → cache DEL", () -> app.houses().renameHouse(id, object, name).id());
    }
    public void remove(ObjectId object) {
        ObjectId id = vm.groveId(); boolean creature = vm.creature(object) != null;
        mutate("Remove " + (creature ? "Whimkin" : "house"), "MongoDB delete → HDEL tile → cache DEL", () -> {
            if (creature) app.creatures().removeCreature(id, object); else app.houses().removeHouse(id, object);
            return null;
        });
    }
    public void assign(ObjectId house, ObjectId creature) {
        ObjectId id = vm.groveId();
        mutate("Assign resident", "Validate same grove / capacity / home → MongoDB update → cache DEL", () -> {
            app.houses().assignResident(id, house, creature); return house;
        });
    }
    public void unassign(ObjectId house, ObjectId creature) {
        ObjectId id = vm.groveId();
        mutate("Unassign resident", "MongoDB resident update → cache DEL", () -> { app.houses().unassignResident(id, house, creature); return null; });
    }
    public void undo() {
        if (!vm.undoEnabled()) return;
        ObjectId id = vm.groveId();
        mutate("Undo Last Placement", "Check undo → MongoDB delete empty house → HDEL tile → clear undo → cache DEL", () -> {
            app.houses().undoLastPlacement(id); return null;
        });
    }
    public void recover(ObjectId id) {
        if (!vm.inEditor.get()) { hallAction("Rebuild Redis Grid", () -> { app.recovery().recover(id); return null; }); return; }
        if (vm.busy.get()) return;
        vm.busy.set(true); vm.activity.set("Rebuilding Redis from MongoDB...");
        submit(() -> { app.recovery().recover(id); return null; }, ignored -> {
            if (closed) return;
            vm.addLog("Recovery complete", "Validate MongoDB → rebuild Redis grid → verify owners → clear stale undo / cache"); refreshCurrent();
        }, failure -> { if (!closed) { message.accept(text(failure)); refreshCurrent(); } });
    }
    public void simulateLoss() {
        ObjectId id = vm.groveId();
        mutate("Simulate Redis loss", "DEL grid:" + id.toHexString() + " only; block edits until recovery", () -> {
            app.inspection().simulateRedisLoss(id); return null;
        });
    }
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
    public void explain() {
        if (vm.busy.get()) return;
        ObjectId id = vm.groveId(); String prefix = vm.prefix; SpiritType type = vm.type == null ? SpiritType.FIRE : vm.type;
        vm.busy.set(true);
        submit(() -> app.queries().explainIndexedQueries(id, prefix, type).toJson(
                org.bson.json.JsonWriterSettings.builder().indent(true).build()), json -> {
            if (!closed) { vm.busy.set(false); explainResult.accept(json); }
        }, this::finishFailure);
    }
    private void finishFailure(Throwable failure) {
        if (closed) return;
        vm.busy.set(false); vm.activity.set("Action could not finish"); rejection.accept(text(failure));
    }
    private static String text(Throwable e) { return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(); }

    public <T> void submit(Callable<T> operation, Consumer<T> success, Consumer<Throwable> failure) {
        backend.submit(operation, success, failure);
    }

    public void shutdown(Runnable cleanup) {
        backend.shutdown(cleanup);
    }

    @Override
    public void close() {
        closed = true;
        backend.shutdown(() -> { if (app != null) app.close(); });
    }
}
