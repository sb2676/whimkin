package whimkin.ui;

import javafx.scene.Group;
import javafx.scene.paint.Color;
import javafx.scene.shape.*;
import whimkin.model.*;

/** Flat vector art. Body appearance is independent of the spirit badge. */
public final class CreatureNode extends Group {
    /**
     * Draws a Whimkin body using its appearance and adds a badge for its spirit type.
     *
     * @param appearance body color and shape
     * @param type spirit type to query or display
     * @param size requested drawing size in pixels
     */
    public CreatureNode(Appearance appearance, SpiritType type, double size) {
        Shape body = switch (appearance.shape()) {
            case CIRCLE -> new Circle(32, 33, 23);
            case ELLIPSE -> new Ellipse(32, 33, 25.6, 20.5);
            case RECTANGLE -> { Rectangle r = new Rectangle(9.6, 13, 44.8, 39.7); r.setArcWidth(12); r.setArcHeight(12); yield r; }
            case POLYGON -> new Polygon(32., 9., 53., 21., 53., 45., 32., 57., 11., 45., 11., 21.);
        };
        Color color = Color.web(appearance.color()); body.setFill(color); body.setStroke(color.deriveColor(0, 1, .58, 1)); body.setStrokeWidth(2);
        Circle left = new Circle(24, 31, 2, Color.web("#34453A"));
        Circle right = new Circle(40, 31, 2, Color.web("#34453A"));
        Arc mouth = new Arc(32, 35, 4, 4, 205, 130); mouth.setFill(null); mouth.setStroke(Color.web("#34453A")); mouth.setStrokeWidth(1.7);
        getChildren().addAll(body, new Circle(18, 38, 4, Color.rgb(255,255,255,.35)),
                new Circle(46, 38, 4, Color.rgb(255,255,255,.35)), left, right, mouth);
        Circle badge = new Circle(51, 14, size < 28 ? 5 : 10, Color.web(Theme.tint(type)));
        badge.setStroke(Color.web("#34453A")); badge.setStrokeWidth(1.3); getChildren().add(badge);
        if (size >= 28) {
            Shape mark = switch (type) {
                case FIRE -> new Polygon(51., 6., 46., 15., 49., 20., 55., 18., 56., 13., 52., 15.);
                case WATER -> new Polygon(51., 6., 46., 15., 48., 20., 54., 20., 56., 15.);
                case EARTH -> new Polygon(46., 9., 54., 11., 52., 18., 48., 20.);
                case AIR -> { Arc a = new Arc(51,14,5,4,30,290); a.setType(ArcType.OPEN); yield a; }
            };
            mark.setFill(type == SpiritType.AIR ? null : Color.web("#34453A"));
            mark.setStroke(Color.web("#34453A")); mark.setStrokeWidth(1.5); getChildren().add(mark);
        }
        setScaleX(size / 64); setScaleY(size / 64);
        setTranslateX((size - 64) / 2); setTranslateY((size - 64) / 2);
        setAccessibleText(Theme.typeName(type) + " Whimkin, " + appearance.shape().name().toLowerCase());
        setMouseTransparent(true);
    }
}
