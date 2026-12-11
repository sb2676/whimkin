package whimkin.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.bson.types.ObjectId;
import whimkin.dto.GroveState;
import whimkin.exception.ConflictException;
import whimkin.exception.ValidationException;
import whimkin.model.*;
import whimkin.persistence.mongo.*;
import static whimkin.service.ManagementSupport.*;

/** Validate and load three sample groves. */
public final class SeedService {
    private final GroveAccess access;
    private final MongoGroveRepository groves;
    private final MongoCreatureRepository creatures;
    private final MongoHouseRepository houses;
    private final RecoveryService recovery;

    /**
     * Connects sample grove loading to authoritative storage and occupancy recovery.
     *
     * @param access per-grove readiness and locking
     * @param groves repository for saved groves
     * @param creatures repository for saved creatures
     * @param houses repository for saved houses
     * @param recovery service that reconciles Redis with MongoDB
     */
    public SeedService(GroveAccess access, MongoGroveRepository groves, MongoCreatureRepository creatures,
                       MongoHouseRepository houses, RecoveryService recovery) {
        this.access = access;
        this.groves = groves;
        this.creatures = creatures;
        this.houses = houses;
        this.recovery = recovery;
    }

    /**
     * Validates and loads a batch of sample groves, rebuilding their Redis occupancy.
     *
     * @return the newly saved grove records
     */
    public List<Grove> seed() {
        return seed(sampleData());
    }

    /**
     * Validates and loads a batch of sample groves, rebuilding their Redis occupancy.
     *
     * @param data input data to validate or render
     * @return the newly saved grove records
     */
    public List<Grove> seed(List<GroveState> data) {
        validate(data);
        data = List.copyOf(data);
        // Check the whole batch before saving any parent or child. Never overwrite user data.
        for (GroveState state : data) {
            if (groves.findById(state.grove().id()).isPresent()
                    || state.creatures().stream().anyMatch(c -> creatures.findById(c.id()).isPresent())
                    || state.houses().stream().anyMatch(h -> houses.findById(h.id()).isPresent())) {
                throw new ConflictException("Seed ids already exist. No seed data was written; existing data is unchanged.");
            }
        }
        for (GroveState state : data) {
            ObjectId id = state.grove().id();
            var lock = access.lock(id);
            lock.lock();
            try {
                if (groves.findById(id).isPresent()) throw new ConflictException("Seed grove already exists.");
                access.block(id);
                write(access, id, () -> {
                    groves.insert(state.grove());
                    for (Creature creature : state.creatures()) creatures.insert(creature);
                    for (House house : state.houses()) houses.insert(house);
                });
                recovery.recover(id);
            } finally {
                lock.unlock();
            }
        }
        return data.stream().map(GroveState::grove).toList();
    }

    /**
     * Checks the entire seed batch for invalid IDs, coordinates, collisions, and residency.
     *
     * @param data input data to validate or render
     */
    public static void validate(List<GroveState> data) {
        if (data == null || data.size() != 3 || data.stream().anyMatch(java.util.Objects::isNull)) {
            throw new ValidationException("Seed data must contain exactly three groves.");
        }
        Set<ObjectId> allIds = new HashSet<>();
        for (GroveState state : data) {
            addId(allIds, state.grove().id());
            Set<Position> tiles = new HashSet<>();
            Set<ObjectId> localCreatures = new HashSet<>();
            for (Creature creature : state.creatures()) {
                addId(allIds, creature.id());
                localCreatures.add(creature.id());
                checkSeedTile(state.grove(), creature.position(), tiles);
            }
            Set<ObjectId> assigned = new HashSet<>();
            for (House house : state.houses()) {
                addId(allIds, house.id());
                checkSeedTile(state.grove(), house.position(), tiles);
                for (ObjectId resident : house.residentIds()) {
                    if (!localCreatures.contains(resident) || !assigned.add(resident)) {
                        throw new ValidationException("Seed residents must exist in the same grove and belong to one house.");
                    }
                }
            }
        }
    }

    /**
     * Tracks a seed identifier and rejects duplicates.
     *
     * @param ids set of identifiers tracked so far
     * @param id MongoDB identifier of the requested record
     */
    private static void addId(Set<ObjectId> ids, ObjectId id) {
        if (!ids.add(id)) throw new ValidationException("Seed ids must be distinct.");
    }

    /**
     * Checks a seed position for bounds and duplicate occupancy.
     *
     * @param grove grove record
     * @param position zero-based tile position
     * @param tiles tile positions already used in the grove
     */
    private static void checkSeedTile(Grove grove, Position position, Set<Position> tiles) {
        checkTile(grove, position);
        if (!tiles.add(position)) throw new ValidationException("Seed objects cannot share a tile.");
    }

    /**
     * Builds the three sample groves and their inhabitants.
     *
     * @return the three sample grove snapshots
     */
    public static List<GroveState> sampleData() {
        String[] groveNames = {"Fern Grove", "Mist Grove", "Ember Grove"};
        String[][] creatureNames = {{"Ember", "Ripple", "Moss", "Zephyr"},
                {"Spark", "River", "Fern", "Wisp"}, {"Flare", "Rain", "Root", "Gust"}};
        String[] colors = {"#E98456", "#5488C5", "#6E9855", "#D8D0EA"};
        List<GroveState> data = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            int base = 5000 + i * 100;
            Grove grove = new Grove(seedId(base), groveNames[i], 6, 5, Instant.parse("2026-01-01T00:00:00Z"));
            List<Creature> spirits = new ArrayList<>();
            for (int j = 0; j < 4; j++) {
                spirits.add(new Creature(seedId(base + j + 1), grove.id(), creatureNames[i][j], SpiritType.values()[j],
                        new Appearance(colors[j], ShapeKind.values()[j]), new Position(j, 0)));
            }
            var homes = List.of(
                    new House(seedId(base + 11), grove.id(), "Fern Cottage", new Position(0, 2), 2,
                            List.of(spirits.get(0).id(), spirits.get(1).id())),
                    new House(seedId(base + 12), grove.id(), "Moss Cottage", new Position(1, 2), 2,
                            List.of(spirits.get(2).id())),
                    new House(seedId(base + 13), grove.id(), "Willow Cottage", new Position(2, 2), 2, List.of()));
            data.add(new GroveState(grove, spirits, homes));
        }
        return List.copyOf(data);
    }

    /**
     * Constructs a deterministic MongoDB identifier from a seed number.
     *
     * @param number numeric seed identifier
     * @return the deterministic MongoDB identifier
     */
    private static ObjectId seedId(int number) {
        return new ObjectId(String.format("%024x", number));
    }
}
