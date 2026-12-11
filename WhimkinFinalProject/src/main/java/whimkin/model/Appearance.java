package whimkin.model;

import java.util.regex.Pattern;
import whimkin.exception.ValidationException;

/** Creature color and shape, independent of spirit type. */
public record Appearance(String color, ShapeKind shape) {
    private static final Pattern RGB_COLOR = Pattern.compile("#[0-9A-Fa-f]{6}");

    /**
     * Validates and normalizes the body color and requires a shape.
     *
     * @param color body color as a hexadecimal string
     * @param shape body shape
     */
    public Appearance {
        if (color == null || !RGB_COLOR.matcher(color).matches() || shape == null) {
            throw new ValidationException("Appearance requires a #RRGGBB color and a shape.");
        }
    }
}
