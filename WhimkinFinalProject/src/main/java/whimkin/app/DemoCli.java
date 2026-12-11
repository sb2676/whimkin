package whimkin.app;

import whimkin.exception.ConflictException;
import whimkin.exception.WhimkinException;
import whimkin.model.Appearance;
import whimkin.model.Position;
import whimkin.model.ShapeKind;
import whimkin.model.SpiritType;

/** Runs the first database integration demonstration. */
public final class DemoCli {
    /**
     * Prevents instantiation of this utility class.
     */
    private DemoCli() {
    }

    /**
     * Runs the placement smoke demo and exits with an appropriate process status.
     *
     * @param args command-line arguments
     */
    public static void main(String[] args) {
        int status = run(args);
        if (status != 0) {
            System.exit(status);
        }
    }

    /**
     * Runs a small placement and collision scenario against the configured databases.
     *
     * @param args command-line arguments
     * @return the process exit status
     */
    private static int run(String[] args) {
        if (args.length == 1 && "--help".equals(args[0])) {
            System.out.println("Usage: DemoCli [demo]");
            return 0;
        }
        if (args.length > 1 || (args.length == 1 && !"demo".equals(args[0]))) {
            System.err.println("Usage: DemoCli [demo]");
            return 2;
        }

        try (var app = WhimkinApplication.open()) {
            var grove = app.groves().createGrove("Fern Grove", 5, 5);
            System.out.printf("Created grove %s (%s).%n", grove.name(), grove.id().toHexString());
            if (app.groves().isRecovering(grove.id())) {
                System.err.println("Grove saved. Recovery is required.");
                return 1;
            }

            var tile = new Position(1, 1);
            var creature = app.creatures().placeCreature(grove.id(), "Ember", SpiritType.FIRE,
                    new Appearance("#E98456", ShapeKind.CIRCLE), tile);
            System.out.printf("Placed %s (%s) at (%d, %d).%n",
                    creature.name(), creature.id().toHexString(), tile.x(), tile.y());
            if (app.groves().isRecovering(grove.id())) {
                System.err.println("Creature saved. Recovery is required.");
                return 1;
            }

            try {
                app.creatures().placeCreature(grove.id(), "Ripple", SpiritType.WATER,
                        new Appearance("#5488C5", ShapeKind.ELLIPSE), tile);
            } catch (ConflictException expected) {
                System.out.println("Collision rejected. " + expected.getMessage());
                return 0;
            }
            System.err.println("Expected the occupied tile to reject the second placement.");
            return 1;
        } catch (WhimkinException failure) {
            System.err.println(failure.getMessage());
            return 1;
        } catch (RuntimeException failure) {
            System.err.println("The demo could not finish. Check the database configuration and logs.");
            return 1;
        }
    }
}
