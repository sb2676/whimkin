package whimkin;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import whimkin.exception.ValidationException;
import whimkin.model.Appearance;
import whimkin.model.Grove;
import whimkin.model.House;
import whimkin.model.Position;
import whimkin.model.ShapeKind;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies model constraints and the derived statistics exposed by DTOs.
 */
class DomainMappingTest {
    /**
     * Checks creature and empty-tile totals with assigned residents counted on their own tiles.
     */
    @Test
    void statisticsExposeCreatureAndEmptyTileTotalsWithoutCountingResidentsTwice() {
        var statistics = new whimkin.dto.GroveStatistics(java.util.Map.of(whimkin.model.SpiritType.FIRE, 4L), 3, 3, 3);
        assertEquals(4, statistics.creatureTotal()); assertEquals(23, statistics.emptyTileCount(6, 5));
        assertThrows(ValidationException.class, () -> statistics.emptyTileCount(1, 1));
    }

    /**
     * Checks that an undo entry requires a cottage ID and tile position.
     */
    @Test
    void undoEntryRequiresHouseAndPosition() {
        assertThrows(ValidationException.class, () -> new whimkin.dto.UndoEntry(null, new Position(0, 0)));
        assertThrows(ValidationException.class, () -> new whimkin.dto.UndoEntry(new ObjectId(), null));
    }

    /**
     * Checks trimming of grove names and rejection of invalid dimensions.
     */
    @Test
    void trimsNamesAndRejectsInvalidGroveDimensions() {
        var id = new ObjectId();
        var now = Instant.now();

        assertEquals("Fern Grove", new Grove(id, "  Fern Grove  ", 1, 50, now).name());
        assertThrows(ValidationException.class, () -> new Grove(id, " ", 5, 5, now));
        assertThrows(ValidationException.class, () -> new Grove(id, "Fern Grove", 5, 51, now));
    }

    /**
     * Checks rejection of negative positions and invalid hexadecimal colors.
     */
    @Test
    void rejectsNegativePositionsAndMalformedColors() {
        assertThrows(ValidationException.class, () -> new Position(-1, 0));
        assertThrows(ValidationException.class, () -> new Appearance("red", ShapeKind.CIRCLE));
        assertEquals("#00ffAB", new Appearance("#00ffAB", ShapeKind.CIRCLE).color());
    }

    /**
     * Checks defensive copying of resident IDs and rejection of duplicate residents.
     */
    @Test
    void houseCopiesResidentsAndRejectsDuplicateIds() {
        var id = new ObjectId();
        var grove = new ObjectId();
        var resident = new ObjectId();
        var tile = new Position(0, 0);
        var residents = new ArrayList<>(List.of(resident));

        var house = new House(id, grove, "Fern House", tile, 2, residents);
        residents.add(resident);

        assertEquals(List.of(resident), house.residentIds());
        assertThrows(ValidationException.class, () -> new House(id, grove, "Fern House", tile, 2, residents));
    }
}
