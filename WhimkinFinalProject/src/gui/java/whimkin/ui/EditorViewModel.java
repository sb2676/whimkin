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
    /**
     * Read model for the open grove, including edit readiness and optional undo and inspection data.
     *
     * @param state grove state to read or render
     * @param stats aggregate counts and resident capacity for the grove
     * @param recovering whether edits are blocked pending recovery
     * @param undo optional latest placement entry
     * @param inspection raw database inspection, when available
     * @param warning message for a partially unavailable snapshot
     */
    public record Snapshot(GroveState state, GroveStatistics stats, boolean recovering,
                           Optional<UndoEntry> undo, GroveInspection inspection, String warning) { }
    /**
     * Grove summary used to render a card in the Grove Hall.
     *
     * @param state grove state to read or render
     * @param stats aggregate counts and resident capacity for the grove
     * @param recovering whether edits are blocked pending recovery
     */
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
    /**
     * Returns the current grove state, or null before a grove is loaded.
     *
     * @return the current state, or {@code null} before opening a grove
     */
    public whimkin.dto.GroveState state() { return snapshot.get() == null ? null : snapshot.get().state(); }
    /**
     * Returns the identifier of the currently loaded grove.
     *
     * @return the identifier of the open grove
     */
    public ObjectId groveId() { return state().grove().id(); }
    /**
     * Checks whether a grove is loaded and can accept an edit.
     *
     * @return {@code true} when the loaded grove is ready and the editor is idle
     */
    public boolean writable() { return state() != null && !snapshot.get().recovering() && !busy.get(); }
    /**
     * Finds a Whimkin by ID in the loaded grove.
     *
     * @param id MongoDB identifier of the requested record
     * @return the matching creature, or {@code null} if absent
     */
    public Creature creature(ObjectId id) {
        return state() == null ? null : state().creatures().stream().filter(c -> c.id().equals(id)).findFirst().orElse(null);
    }
    /**
     * Finds a cottage by ID in the loaded grove.
     *
     * @param id MongoDB identifier of the requested record
     * @return the matching cottage, or {@code null} if absent
     */
    public House house(ObjectId id) {
        return state() == null ? null : state().houses().stream().filter(h -> h.id().equals(id)).findFirst().orElse(null);
    }
    /**
     * Finds the cottage to which the indicated Whimkin is assigned.
     *
     * @param creature creature ID to use for the assignment
     * @return the creature's cottage, or {@code null} if unassigned
     */
    public House home(ObjectId creature) {
        return state().houses().stream().filter(h -> h.residentIds().contains(creature)).findFirst().orElse(null);
    }
    /**
     * Finds the tile occupied by a Whimkin or cottage.
     *
     * @param id MongoDB identifier of the requested record
     * @return the object's tile, or {@code null} if the object is absent
     */
    public Position position(ObjectId id) {
        Creature c = creature(id); House h = house(id);
        return c != null ? c.position() : h == null ? null : h.position();
    }
    /**
     * Checks editing readiness and eligibility for the latest placement undo.
     *
     * @return {@code true} when the editor can undo the recorded placement
     */
    public boolean undoEnabled() { return writable() && eligibleUndo(state(), snapshot.get().undo()); }
    /**
     * Checks that the recorded cottage still occupies its placement tile and has no residents.
     *
     * @param state grove state to read or render
     * @param undo optional latest placement entry
     * @return {@code true} when the recorded cottage still qualifies for undo
     */
    public static boolean eligibleUndo(GroveState state, Optional<UndoEntry> undo) {
        return undo.filter(e -> state.houses().stream().anyMatch(h -> h.id().equals(e.houseId())
                && h.position().equals(e.position()) && h.residentIds().isEmpty())).isPresent();
    }
    /**
     * Builds the grid fields and owner IDs expected from the saved grove.
     *
     * @param state grove state to read or render
     * @return the expected Redis tile fields and owner IDs
     */
    public static Map<String, String> expectedGrid(GroveState state) {
        Map<String, String> expected = new HashMap<>();
        state.creatures().forEach(c -> expected.put(tile(c.position()), c.id().toHexString()));
        state.houses().forEach(h -> expected.put(tile(h.position()), h.id().toHexString()));
        return Map.copyOf(expected);
    }
    /**
     * Formats a position as the comma-separated Redis tile field.
     *
     * @param p tile position or collection entry
     * @return the comma-separated coordinates
     */
    public static String tile(Position p) { return p.x() + "," + p.y(); }
    /**
     * Describes whether the inspected cache is missing, expiring, or persistent.
     *
     * @param redis Redis client or inspection data
     * @return the cache status and expiration text
     */
    public static String cacheText(RedisInspection redis) {
        if (!redis.cachePresent() || redis.cacheTtlSeconds() == -2) return "Missing / expired";
        if (redis.cacheTtlSeconds() == -1) return "Cached · no expiry";
        return "Cached · " + redis.cacheTtlSeconds() + "s remaining";
    }
    /**
     * Prepends an operation result to the bounded inspector log.
     *
     * @param action action to run or display
     * @param expectedSteps expected database steps associated with the action
     */
    public void addLog(String action, String expectedSteps) {
        log.add(0, LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss")) + "  " + action
                + (expectedSteps.isBlank() ? "" : "\nExpected steps: " + expectedSteps));
        while (log.size() > 20) log.removeLast();
    }
}
