package whimkin.model;

/** Zero-based grid coordinates. */
public record Position(int x, int y) {
    // Validation and defensive copies are intentionally deferred.
}
