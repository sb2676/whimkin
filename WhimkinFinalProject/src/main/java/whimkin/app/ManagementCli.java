package whimkin.app;

import java.util.Locale;
import java.util.Scanner;
import org.bson.types.ObjectId;
import whimkin.exception.WhimkinException;
import whimkin.model.*;

/** Small interactive editor. Selection belongs to this CLI session. */
public final class ManagementCli {
    /**
     * Prevents instantiation of this utility class.
     */
    private ManagementCli() { }

    /**
     * Starts the terminal editor and propagates its exit status.
     *
     * @param args command-line arguments
     */
    public static void main(String[] args) {
        if (args.length == 1 && args[0].equals("--help")) {
            printHelp();
            return;
        }
        if (args.length != 0) {
            System.err.println("Usage: ManagementCli [--help]");
            System.exit(2);
        }
        int status = run();
        if (status != 0) System.exit(status);
    }

    /**
     * Parses launch arguments and processes editor commands against the configured databases.
     *
     * @return the process exit status
     */
    private static int run() {
        try (var app = WhimkinApplication.open(); var input = new Scanner(System.in)) {
            ObjectId selected = null;
            printHelp();
            while (true) {
                System.out.print("whimkin> ");
                System.out.flush();
                if (!input.hasNextLine()) return 0;
                String command = input.nextLine().strip();
                if (command.equals("quit")) return 0;
                if (command.isEmpty()) continue;
                try {
                    switch (command) {
                        case "help" -> printHelp();
                        case "groves" -> app.groves().listGroves().forEach(System.out::println);
                        case "seed" -> app.seed().seed().forEach(System.out::println);
                        case "stats-all" -> app.queries().statisticsAllGroves().forEach((id, stats) ->
                                System.out.println(id.toHexString() + " " + stats));
                        case "create" -> {
                            var grove = app.groves().createGrove(read(input, "Name"),
                                    number(input, "Width"), number(input, "Height"));
                            selected = grove.id();
                            System.out.println("Selected " + grove);
                        }
                        case "select" -> {
                            var grove = app.groves().selectGrove(id(input, "Grove id"));
                            selected = grove.id();
                            System.out.println("Selected " + grove);
                        }
                        default -> {
                            if (selected == null) {
                                System.out.println("Create or select a grove first.");
                                continue;
                            }
                            switch (command) {
                                case "rename" -> System.out.println(app.groves().renameGrove(selected, read(input, "Name")));
                                case "delete" -> {
                                    app.groves().deleteGrove(selected);
                                    selected = null;
                                }
                                case "show" -> {
                                    var state = app.groves().getState(selected);
                                    System.out.println(state.grove());
                                    state.creatures().forEach(System.out::println);
                                    state.houses().forEach(System.out::println);
                                }
                                case "inspect" -> System.out.println(app.inspection().inspect(selected));
                                case "recover" -> {
                                    app.recovery().recover(selected);
                                    System.out.println("Recovery completed.");
                                }
                                case "search" -> app.queries().searchByNamePrefix(selected,
                                        read(input, "Name prefix (case-sensitive)")).forEach(System.out::println);
                                case "filter" -> app.queries().filterBySpiritType(selected, type(input)).forEach(System.out::println);
                                case "unassigned" -> app.queries().unassignedCreatures(selected).forEach(System.out::println);
                                case "stats" -> System.out.println(app.queries().statistics(selected));
                                case "occupancy" -> app.queries().houseOccupancy(selected).forEach(h ->
                                        System.out.println(h + " vacantCapacity=" + h.vacantCapacity()));
                                case "explain" -> {
                                    var evidence = app.queries().explainIndexedQueries(selected,
                                            read(input, "Name prefix (case-sensitive)"), type(input));
                                    saveExplain(selected, evidence);
                                }
                                case "creature-add" -> System.out.println(app.creatures().placeCreature(selected,
                                        read(input, "Name"), type(input), appearance(input), position(input)));
                                case "creature-edit" -> System.out.println(app.creatures().editCreature(selected,
                                        id(input, "Creature id"), read(input, "Name"), type(input), appearance(input)));
                                case "creature-move" -> System.out.println(app.creatures().moveCreature(selected,
                                        id(input, "Creature id"), position(input)));
                                case "creature-remove" -> app.creatures().removeCreature(selected, id(input, "Creature id"));
                                case "house-add" -> System.out.println(app.houses().placeHouse(selected,
                                        read(input, "Name"), position(input)));
                                case "house-edit" -> System.out.println(app.houses().renameHouse(selected,
                                        id(input, "House id"), read(input, "Name")));
                                case "house-move" -> System.out.println(app.houses().moveHouse(selected,
                                        id(input, "House id"), position(input)));
                                case "house-remove" -> app.houses().removeHouse(selected, id(input, "House id"));
                                case "assign" -> System.out.println(app.houses().assignResident(selected,
                                        id(input, "House id"), id(input, "Creature id")));
                                case "unassign" -> System.out.println(app.houses().unassignResident(selected,
                                        id(input, "House id"), id(input, "Creature id")));
                                case "undo" -> System.out.println("Undid placement: " + app.houses().undoLastPlacement(selected));
                                default -> System.out.println("Unknown command: " + command);
                            }
                        }
                    }
                    if (selected != null && app.groves().isRecovering(selected)) {
                        System.out.println("This grove requires recovery before further writes.");
                    }
                } catch (WhimkinException | IllegalArgumentException failure) {
                    System.err.println(failure.getMessage());
                }
            }
        } catch (RuntimeException failure) {
            System.err.println("Editor stopped: " + failure.getMessage());
            return 1;
        }
    }

    /**
     * Prints the commands supported by the interactive editor.
     */
    private static void printHelp() {
        System.out.println("Commands: help, groves, create, select, rename, delete, show,");
        System.out.println("creature-add, creature-edit, creature-move, creature-remove,");
        System.out.println("house-add, house-edit, house-move, house-remove, assign, unassign, undo, quit");
        System.out.println("recover (rebuild selected grove's Redis state)");
        System.out.println("seed, stats-all, search, filter, unassigned, stats, occupancy, explain");
        System.out.println("inspect (read actual Redis keys and local recovery/cache flags)");
    }

    /**
     * Prompts for a value and reads one line from the command input.
     *
     * @param input reader supplying command input
     * @param label text to display on the control
     * @return the next input line
     */
    private static String read(Scanner input, String label) {
        System.out.print(label + ": ");
        return input.nextLine().strip();
    }

    /**
     * Saves MongoDB execution statistics for the selected grove's indexed queries.
     *
     * @param groveId grove's MongoDB identifier
     * @param evidence execution or test evidence to record
     */
    private static void saveExplain(ObjectId groveId, org.bson.Document evidence) {
        var path = java.nio.file.Path.of("target", "query-evidence", groveId.toHexString() + ".json");
        try {
            java.nio.file.Files.createDirectories(path.getParent());
            java.nio.file.Files.writeString(path, evidence.toJson(org.bson.json.JsonWriterSettings.builder().indent(true).build()));
            System.out.println("Saved executionStats to " + path.toAbsolutePath());
        } catch (java.io.IOException cause) {
            throw new WhimkinException("Could not save query evidence to " + path.toAbsolutePath(), cause);
        }
    }

    /**
     * Reads a prompted integer value from the command input.
     *
     * @param input reader supplying command input
     * @param label text to display on the control
     * @return the parsed integer
     */
    private static int number(Scanner input, String label) {
        return Integer.parseInt(read(input, label));
    }

    /**
     * Reads a prompted MongoDB object ID.
     *
     * @param input reader supplying command input
     * @param label text to display on the control
     * @return the parsed MongoDB identifier
     */
    private static ObjectId id(Scanner input, String label) {
        return new ObjectId(read(input, label));
    }

    /**
     * Reads both coordinates of a tile.
     *
     * @param input reader supplying command input
     * @return the parsed position
     */
    private static Position position(Scanner input) {
        return new Position(number(input, "X"), number(input, "Y"));
    }

    /**
     * Reads a spirit type from the command input.
     *
     * @param input reader supplying command input
     * @return the selected spirit type
     */
    private static SpiritType type(Scanner input) {
        return SpiritType.valueOf(read(input, "Spirit type (FIRE/WATER/EARTH/AIR)").toUpperCase(Locale.ROOT));
    }

    /**
     * Reads a body color and shape from the command input.
     *
     * @param input reader supplying command input
     * @return the selected color and shape
     */
    private static Appearance appearance(Scanner input) {
        return new Appearance(read(input, "Color (#RRGGBB)"), ShapeKind.valueOf(
                read(input, "Shape (CIRCLE/ELLIPSE/RECTANGLE/POLYGON)").toUpperCase(Locale.ROOT)));
    }
}
