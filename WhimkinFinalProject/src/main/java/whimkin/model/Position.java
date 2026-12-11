package whimkin.model;

import whimkin.exception.ValidationException;

/** Zero-based grid coordinates. */
public record Position(int x, int y) {
    public Position {
        if (x < 0 || y < 0) {
            throw new ValidationException("Tile coordinates must be non-negative.");
        }
    }
}
