package whimkin.dto;

import java.util.List;
import whimkin.model.Creature;
import whimkin.model.Grove;
import whimkin.model.House;

/** Assembled state for a grove read. */
public record GroveState(Grove grove, List<Creature> creatures, List<House> houses) {
    /**
     * Creates a grove snapshot with defensive copies of its occupant lists.
     *
     * @param grove grove record
     * @param creatures creature records or repository
     * @param houses cottage records or repository
     */
    public GroveState {
        java.util.Objects.requireNonNull(grove);
        creatures = List.copyOf(creatures);
        houses = List.copyOf(houses);
        if (creatures.stream().anyMatch(c -> !c.groveId().equals(grove.id()))
                || houses.stream().anyMatch(h -> !h.groveId().equals(grove.id()))) {
            throw new whimkin.exception.ValidationException("State contains an object from another grove.");
        }
    }
}
