package whimkin.ui;

import java.util.Optional;
import java.util.function.Consumer;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Window;
import whimkin.model.Grove;

/**
 * Common JavaFX dialogs for editing, confirmation, and read-only reports.
 */
final class EditorDialogs {
    /**
     * Prevents instantiation of this utility class.
     */
    private EditorDialogs() { }
    /**
     * Applies the Whimkin stylesheet and associates the dialog with its owner.
     *
     * @param dialog dialog to style
     * @param owner window that owns the dialog
     */
    static void style(Dialog<?> dialog, Window owner) {
        dialog.initOwner(owner); dialog.getDialogPane().getStylesheets().add(
                Theme.class.getResource("/whimkin/ui/meadow.css").toExternalForm());
        dialog.getDialogPane().setMinWidth(420);
    }
    /**
     * Prompts for the name and dimensions of a new grove.
     *
     * @param owner window that owns the dialog
     * @param controller controller for the current editor
     */
    static void create(Window owner, EditorController controller) {
        Dialog<ButtonType> dialog = new Dialog<>(); dialog.setTitle("Plant a new grove"); style(dialog, owner);
        TextField name = new TextField(); name.setPromptText("A little place to call home"); name.setAccessibleText("Grove name");
        Label counter = Theme.label("0 / 40", "muted");
        name.textProperty().addListener((o,a,b) -> counter.setText(b.length() + " / 40"));
        Spinner<Integer> width = new Spinner<>(1,50,6), height = new Spinner<>(1,50,5);
        width.setAccessibleText("Width"); height.setAccessibleText("Height");
        GridPane preview = new GridPane(); preview.setHgap(2); preview.setVgap(2);
        Runnable draw = () -> {
            preview.getChildren().clear();
            double size = Math.min(20, 280.0 / Math.max(width.getValue(),height.getValue()));
            for (int y=0;y<height.getValue();y++) for (int x=0;x<width.getValue();x++) {
                Region tile = new Region(); tile.setPrefSize(size,size); tile.getStyleClass().add((x+y)%2==0?"mini-a":"mini-b"); preview.add(tile,x,y);
            }
        };
        width.valueProperty().addListener((o,a,b) -> draw.run()); height.valueProperty().addListener((o,a,b) -> draw.run()); draw.run();
        VBox form = new VBox(12, Theme.label("Name", "field-label"), name, counter,
                new HBox(12,new VBox(4,new Label("Width"),width),new VBox(4,new Label("Height"),height)),
                preview,Theme.label("Size is fixed after creation. Names contain 1–40 characters.","muted"));
        dialog.getDialogPane().setContent(form); ButtonType create = new ButtonType("Create grove",ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.CANCEL,create);
        Node submit = dialog.getDialogPane().lookupButton(create); submit.getStyleClass().add("primary");
        submit.disableProperty().bind(name.textProperty().isEmpty().or(name.textProperty().length().greaterThan(40)));
        dialog.showAndWait().filter(create::equals).ifPresent(r -> controller.createGrove(name.getText(),width.getValue(),height.getValue()));
    }
    /**
     * Prompts for a replacement name and forwards a confirmed value.
     *
     * @param owner window that owns the dialog
     * @param title title to show in the interface
     * @param old previous position or grove snapshot
     * @param result result of the completed operation
     */
    static void rename(Window owner, String title, String old, Consumer<String> result) {
        TextInputDialog dialog = new TextInputDialog(old); dialog.setTitle(title); dialog.setHeaderText(title);
        dialog.setContentText("Name (1–40 characters)"); style(dialog, owner); dialog.showAndWait().ifPresent(result);
    }
    /**
     * Shows a confirmation prompt with a custom label for the confirming action.
     *
     * @param owner window that owns the dialog
     * @param title title to show in the interface
     * @param detail explanatory text
     * @param action action to run or display
     * @return {@code true} if the user confirms the action
     */
    static boolean confirm(Window owner, String title, String detail, String action) {
        Alert dialog = new Alert(Alert.AlertType.CONFIRMATION); dialog.setTitle(title); dialog.setHeaderText(title);
        dialog.setContentText(detail); style(dialog,owner);
        ButtonType yes = new ButtonType(action,ButtonBar.ButtonData.OK_DONE);
        dialog.getButtonTypes().setAll(ButtonType.CANCEL,yes); dialog.getDialogPane().lookupButton(yes).getStyleClass().add("danger");
        return dialog.showAndWait().filter(yes::equals).isPresent();
    }
    /**
     * Displays selectable text in a read-only dialog.
     *
     * @param owner window that owns the dialog
     * @param title title to show in the interface
     * @param content content to display
     */
    static void text(Window owner, String title, String content) {
        Dialog<ButtonType> dialog = new Dialog<>(); style(dialog,owner); dialog.setTitle(title);
        TextArea area = new TextArea(content); area.setEditable(false); area.setWrapText(false); area.getStyleClass().add("mono");
        area.setPrefSize(760,500); dialog.getDialogPane().setContent(area); dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE); dialog.show();
    }
}
