package whimkin.ui;

import javafx.animation.*;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.text.Font;
import javafx.util.Duration;
import whimkin.model.SpiritType;

/**
 * Shared styling and animation helpers for the JavaFX editor.
 */
public final class Theme {
    public static final boolean MOTION = !Boolean.getBoolean("whimkin.reduceMotion");
    public static final Duration SOFT = Duration.millis(MOTION ? 180 : 1);
    /**
     * Prevents instantiation of this utility class.
     */
    private Theme() { }
    /**
     * Loads the bundled fonts and attaches the Whimkin stylesheet to a scene.
     *
     * @param scene scene that receives the stylesheet and fonts
     */
    public static void install(Scene scene) {
        var font = Theme.class.getResourceAsStream("/whimkin/ui/Nunito-Regular.ttf");
        if (font != null) Font.loadFont(font, 14);
        var bold = Theme.class.getResourceAsStream("/whimkin/ui/Nunito-Bold.ttf");
        if (bold != null) Font.loadFont(bold, 14);
        scene.getStylesheets().add(Theme.class.getResource("/whimkin/ui/meadow.css").toExternalForm());
    }
    /**
     * Creates a wrapping label with the requested style classes.
     *
     * @param text display text
     * @param style JavaFX CSS style classes
     * @return the configured label
     */
    public static Label label(String text, String style) {
        Label label = new Label(text); label.getStyleClass().add(style); label.setWrapText(true); return label;
    }
    /**
     * Creates a button that invokes the supplied action.
     *
     * @param text display text
     * @param action action to run or display
     * @param styles JavaFX CSS style classes
     * @return the configured action button
     */
    public static Button button(String text, Runnable action, String... styles) {
        Button button = new Button(text); button.getStyleClass().addAll(styles);
        button.setOnAction(e -> action.run()); return button;
    }
    /**
     * Creates a vertical card with Whimkin styling.
     *
     * @param children nodes to place in the container
     * @return the configured display card
     */
    public static VBox card(Node... children) {
        VBox box = new VBox(12, children); box.getStyleClass().add("card"); return box;
    }
    /**
     * Creates a flexible spacer for horizontal layouts.
     *
     * @return the flexible spacer
     */
    public static Region spacer() { Region r = new Region(); HBox.setHgrow(r, Priority.ALWAYS); return r; }
    /**
     * Returns the matching symbol for a spirit type.
     *
     * @param type spirit type to query or display
     * @return the matching symbol for a spirit type
     */
    public static String emblem(SpiritType type) {
        return switch (type) { case FIRE -> "♨"; case WATER -> "◊"; case EARTH -> "♧"; case AIR -> "≈"; };
    }
    /**
     * Formats a spirit type as a title-cased label.
     *
     * @param type spirit type to query or display
     * @return the formatted text
     */
    public static String typeName(SpiritType type) {
        String s = type.name(); return s.charAt(0) + s.substring(1).toLowerCase();
    }
    /**
     * Returns the display tint for a spirit type.
     *
     * @param type spirit type to query or display
     * @return the display tint for a spirit type
     */
    public static String tint(SpiritType type) {
        return switch (type) { case FIRE -> "#FFB9A3"; case WATER -> "#A5D8F6"; case EARTH -> "#E6CD92"; case AIR -> "#D9CCF6"; };
    }
    /**
     * Runs a brief rejection animation when motion is enabled.
     *
     * @param node JavaFX node to configure or animate
     */
    public static void shake(Node node) {
        if (!MOTION || node == null) return;
        TranslateTransition t = new TranslateTransition(Duration.millis(40), node);
        t.setFromX(-4); t.setToX(4); t.setCycleCount(6); t.setAutoReverse(true);
        t.setOnFinished(e -> node.setTranslateX(0)); t.play();
    }
    /**
     * Runs a brief scale animation when motion is enabled.
     *
     * @param node JavaFX node to configure or animate
     */
    public static void pulse(Node node) {
        if (!MOTION || node == null) return;
        ScaleTransition t = new ScaleTransition(SOFT, node); t.setFromX(.94); t.setFromY(.94);
        t.setToX(1); t.setToY(1); t.setInterpolator(Interpolator.EASE_OUT); t.play();
    }
    /**
     * Shows a temporary highlight ring on a tile when motion is enabled.
     *
     * @param tile zero-based tile coordinates
     */
    public static void ring(StackPane tile) {
        if(!MOTION||tile==null)return;
        double size=tile.getPrefWidth();
        var ring=new javafx.scene.shape.Circle(size/2,size/2,size*.33);
        ring.setManaged(false);ring.setFill(null);ring.setStroke(javafx.scene.paint.Color.web("#629D7A"));ring.setStrokeWidth(2);ring.setMouseTransparent(true);tile.getChildren().add(ring);
        ScaleTransition scale=new ScaleTransition(Duration.millis(400),ring);scale.setFromX(.7);scale.setFromY(.7);scale.setToX(1.35);scale.setToY(1.35);
        FadeTransition fade=new FadeTransition(Duration.millis(400),ring);fade.setFromValue(.9);fade.setToValue(0);
        ParallelTransition motion=new ParallelTransition(scale,fade);motion.setOnFinished(e->tile.getChildren().remove(ring));motion.play();
    }
}
