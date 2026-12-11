package whimkin.dto;

import java.util.List;
import whimkin.model.Creature;
import whimkin.model.Grove;
import whimkin.model.House;

/** Assembled state for a grove read. */
public record GroveState(Grove grove, List<Creature> creatures, List<House> houses) {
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
