package whimkin.ui;

import javafx.animation.*;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.text.Font;
import javafx.util.Duration;
import whimkin.model.SpiritType;

public final class Theme {
    public static final boolean MOTION = !Boolean.getBoolean("whimkin.reduceMotion");
    public static final Duration SOFT = Duration.millis(MOTION ? 180 : 1);
    private Theme() { }
    public static void install(Scene scene) {
        var font = Theme.class.getResourceAsStream("/whimkin/ui/Nunito-Regular.ttf");
        if (font != null) Font.loadFont(font, 14);
        var bold = Theme.class.getResourceAsStream("/whimkin/ui/Nunito-Bold.ttf");
        if (bold != null) Font.loadFont(bold, 14);
        scene.getStylesheets().add(Theme.class.getResource("/whimkin/ui/meadow.css").toExternalForm());
    }
    public static Label label(String text, String style) {
        Label label = new Label(text); label.getStyleClass().add(style); label.setWrapText(true); return label;
    }
    public static Button button(String text, Runnable action, String... styles) {
        Button button = new Button(text); button.getStyleClass().addAll(styles);
        button.setOnAction(e -> action.run()); return button;
    }
    public static VBox card(Node... children) {
        VBox box = new VBox(12, children); box.getStyleClass().add("card"); return box;
    }
    public static Region spacer() { Region r = new Region(); HBox.setHgrow(r, Priority.ALWAYS); return r; }
    public static String emblem(SpiritType type) {
        return switch (type) { case FIRE -> "♨"; case WATER -> "◊"; case EARTH -> "♧"; case AIR -> "≈"; };
    }
    public static String typeName(SpiritType type) {
        String s = type.name(); return s.charAt(0) + s.substring(1).toLowerCase();
    }
    public static String tint(SpiritType type) {
        return switch (type) { case FIRE -> "#FFB9A3"; case WATER -> "#A5D8F6"; case EARTH -> "#E6CD92"; case AIR -> "#D9CCF6"; };
    }
    public static void shake(Node node) {
        if (!MOTION || node == null) return;
        TranslateTransition t = new TranslateTransition(Duration.millis(40), node);
        t.setFromX(-4); t.setToX(4); t.setCycleCount(6); t.setAutoReverse(true);
        t.setOnFinished(e -> node.setTranslateX(0)); t.play();
    }
    public static void pulse(Node node) {
        if (!MOTION || node == null) return;
        ScaleTransition t = new ScaleTransition(SOFT, node); t.setFromX(.94); t.setFromY(.94);
        t.setToX(1); t.setToY(1); t.setInterpolator(Interpolator.EASE_OUT); t.play();
    }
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
