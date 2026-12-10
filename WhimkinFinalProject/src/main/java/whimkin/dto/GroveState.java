package whimkin.dto;

import java.util.List;
import whimkin.model.Creature;
import whimkin.model.Grove;
import whimkin.model.House;

/** Assembled state for a grove read. */
public record GroveState(Grove grove, List<Creature> creatures, List<House> houses) {
    // Validation and defensive copies are intentionally deferred.
}
