package whimkin.model;

import whimkin.exception.ValidationException;

/** Zero-based grid coordinates. */
public record Position(int x, int y) {
    /**
     * Creates a zero-based tile position with nonnegative coordinates.
     *
     * @param x zero-based column
     * @param y zero-based row
     */
    public Position {
        if (x < 0 || y < 0) {
            throw new ValidationException("Tile coordinates must be non-negative.");
        }
    }
}
