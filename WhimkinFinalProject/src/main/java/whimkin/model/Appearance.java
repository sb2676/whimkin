package whimkin.model;

/** Creature color and shape, independent of spirit type. */
public record Appearance(String color, ShapeKind shape) {
    // Validation and defensive copies are intentionally deferred.
}
