package whimkin.ui;

import javafx.scene.Group;
import javafx.scene.paint.Color;
import javafx.scene.shape.*;

/**
 * Vector cottage graphic with indicators for resident occupancy.
 */
public final class HouseNode extends Group {
    /**
     * Draws a cottage scaled to the requested size with one lit indicator per resident.
     *
     * @param residents resident IDs or number of assigned residents
     * @param size requested drawing size in pixels
     */
    public HouseNode(int residents, double size) {
        Rectangle wall = new Rectangle(12, 26, 40, 31); wall.setArcWidth(6); wall.setArcHeight(6);
        wall.setFill(Color.web("#FFF3DC")); wall.setStroke(Color.web("#866F59")); wall.setStrokeWidth(1.5);
        Polygon roof = new Polygon(6., 28., 32., 7., 58., 28.); roof.setFill(Color.web("#F2A9A3"));
        roof.setStroke(Color.web("#A46B67")); roof.setStrokeWidth(1.5);
        Rectangle door = new Rectangle(26, 39, 12, 18); door.setArcWidth(10); door.setArcHeight(10); door.setFill(Color.web("#B3CDA0"));
        getChildren().addAll(wall, roof, door);
        for (int i = 0; i < 2; i++) {
            Circle lantern = new Circle(19 + i * 26, 34, 4.5, Color.web(i < residents ? "#FFD96B" : "#E4E0D0"));
            lantern.setStroke(Color.web("#866F59")); getChildren().add(lantern);
        }
        setScaleX(size / 64); setScaleY(size / 64);
        setTranslateX((size - 64) / 2); setTranslateY((size - 64) / 2);
        setAccessibleText("House, " + residents + " of 2 residents"); setMouseTransparent(true);
    }
}
