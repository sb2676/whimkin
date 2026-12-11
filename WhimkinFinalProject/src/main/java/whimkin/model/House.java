package whimkin.model;

import java.util.List;
import java.util.Objects;
import org.bson.types.ObjectId;
import whimkin.exception.ValidationException;

/** A house and its resident references. */
public record House(ObjectId id, ObjectId groveId, String name,
                    Position position, int capacity, List<ObjectId> residentIds) {
    public House {
        name = Grove.validatedName(name);
        if (id == null || groveId == null || position == null) {
            throw new ValidationException("A house requires ids and a position.");
        }
        if (capacity != 2 || residentIds == null || residentIds.size() > capacity
                || residentIds.stream().anyMatch(Objects::isNull)
                || residentIds.stream().distinct().count() != residentIds.size()) {
            throw new ValidationException("A house has capacity for two distinct residents.");
        }
        residentIds = List.copyOf(residentIds);
    }
}
