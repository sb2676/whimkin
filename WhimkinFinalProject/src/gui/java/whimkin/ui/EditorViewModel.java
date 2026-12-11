package whimkin.ui;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import javafx.beans.property.*;
import javafx.collections.*;
import org.bson.types.ObjectId;
import whimkin.dto.*;
import whimkin.model.*;

/** UI state only. Database work belongs to EditorController's ordered worker. */
public final class EditorViewModel {
    public record Snapshot(GroveState state, GroveStatistics stats, boolean recovering,
                           Optional<UndoEntry> undo, GroveInspection inspection, String warning) { }
    public record Card(GroveState state, GroveStatistics stats, boolean recovering) { }
    public final BooleanProperty busy = new SimpleBooleanProperty(false);
    public final BooleanProperty connected = new SimpleBooleanProperty(false);
    public final BooleanProperty inEditor = new SimpleBooleanProperty(false);
    public final StringProperty startupError = new SimpleStringProperty("");
    public final StringProperty activity = new SimpleStringProperty("Connecting to your meadow...");
    public final StringProperty lastWrite = new SimpleStringProperty("No writes this session");
    public final StringProperty fieldError = new SimpleStringProperty("");
    public final ObjectProperty<Snapshot> snapshot = new SimpleObjectProperty<>();
    public final ObjectProperty<GroveInspection> inspection = new SimpleObjectProperty<>();
    public final ObjectProperty<ObjectId> selection = new SimpleObjectProperty<>();
    public final ObservableList<Card> cards = FXCollections.observableArrayList();
    public final ObservableList<String> log = FXCollections.observableArrayList();
    public final ObjectProperty<Set<ObjectId>> matches = new SimpleObjectProperty<>(Set.of());
    public String prefix = "";
    public SpiritType type;
    public boolean unassignedOnly;
    public whimkin.dto.GroveState state() { return snapshot.get() == null ? null : snapshot.get().state(); }
    public ObjectId groveId() { return state().grove().id(); }
    public boolean writable() { return state() != null && !snapshot.get().recovering() && !busy.get(); }
    public Creature creature(ObjectId id) {
        return state() == null ? null : state().creatures().stream().filter(c -> c.id().equals(id)).findFirst().orElse(null);
    }
    public House house(ObjectId id) {
        return state() == null ? null : state().houses().stream().filter(h -> h.id().equals(id)).findFirst().orElse(null);
    }
    public House home(ObjectId creature) {
        return state().houses().stream().filter(h -> h.residentIds().contains(creature)).findFirst().orElse(null);
    }
    public Position position(ObjectId id) {
        Creature c = creature(id); House h = house(id);
        return c != null ? c.position() : h == null ? null : h.position();
    }
    public boolean undoEnabled() { return writable() && eligibleUndo(state(), snapshot.get().undo()); }
    public static boolean eligibleUndo(GroveState state, Optional<UndoEntry> undo) {
        return undo.filter(e -> state.houses().stream().anyMatch(h -> h.id().equals(e.houseId())
                && h.position().equals(e.position()) && h.residentIds().isEmpty())).isPresent();
    }
    public static Map<String, String> expectedGrid(GroveState state) {
        Map<String, String> expected = new HashMap<>();
        state.creatures().forEach(c -> expected.put(tile(c.position()), c.id().toHexString()));
        state.houses().forEach(h -> expected.put(tile(h.position()), h.id().toHexString()));
        return Map.copyOf(expected);
    }
    public static String tile(Position p) { return p.x() + "," + p.y(); }
    public static String cacheText(RedisInspection redis) {
        if (!redis.cachePresent() || redis.cacheTtlSeconds() == -2) return "Missing / expired";
        if (redis.cacheTtlSeconds() == -1) return "Cached · no expiry";
        return "Cached · " + redis.cacheTtlSeconds() + "s remaining";
    }
    public void addLog(String action, String expectedSteps) {
        log.add(0, LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss")) + "  " + action
                + (expectedSteps.isBlank() ? "" : "\nExpected steps: " + expectedSteps));
        while (log.size() > 20) log.removeLast();
    }
}
