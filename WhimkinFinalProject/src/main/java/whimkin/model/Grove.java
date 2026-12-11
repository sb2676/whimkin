package whimkin.model;

import java.time.Instant;
import org.bson.types.ObjectId;
import whimkin.exception.ValidationException;

/** A fixed-size grove. */
public record Grove(ObjectId id, String name, int width, int height, Instant createdAt) {
    public Grove {
        name = validatedName(name);
        if (id == null || createdAt == null) {
            throw new ValidationException("A grove requires an id and creation time.");
        }
        if (width < 1 || width > 50 || height < 1 || height > 50) {
            throw new ValidationException("Grove dimensions must each be between 1 and 50.");
        }
    }

    static String validatedName(String name) {
        String trimmed = name == null ? "" : name.strip();
        if (trimmed.isEmpty() || trimmed.length() > 40) {
            throw new ValidationException("Names must contain 1 to 40 characters.");
        }
        return trimmed;
    }
}
