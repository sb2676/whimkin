package whimkin.ui;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.layout.*;
import javafx.geometry.*;
import javafx.animation.*;
import javafx.util.Duration;
import javafx.stage.Stage;
import javafx.stage.Screen;

/** One-window JavaFX editor over the existing headless services. */
public final class WhimkinFxApplication extends Application {
    private final EditorController controller = new EditorController();
    private final StackPane root = new StackPane();
    private final Label toast = Theme.label("", "toast");
    private final PauseTransition toastLifetime = new PauseTransition(Duration.seconds(6));
    private final Timeline polling = new Timeline(new KeyFrame(Duration.seconds(1), e -> controller.pollInspection()));
    private EditorView editor;
    private GroveHallView hall;

    /**
     * Initializes JavaFX, starts the backend connection, and displays the startup screen.
     *
     * @param stage primary JavaFX window
     */
    @Override
    public void start(Stage stage) {
        if (getParameters().getRaw().contains("--check-runtime")) {
            controller.submit(() -> {
                if (Platform.isFxApplicationThread()) throw new IllegalStateException("Backend ran on JavaFX thread.");
                return Thread.currentThread().getName();
            }, thread -> {
                System.out.println("JavaFX runtime ready; backend=" + thread + "; callbackOnFx=" + Platform.isFxApplicationThread());
                Platform.exit();
            }, failure -> {
                failure.printStackTrace();
                Platform.exit();
            });
            return;
        }
        stage.setTitle("Whimkin · your little meadow");
        stage.setMinWidth(1280); stage.setMinHeight(760);
        var available=Screen.getPrimary().getVisualBounds();
        Scene scene = new Scene(root, Math.min(1440,available.getWidth()-16), Math.min(900,available.getHeight()-48));
        Theme.install(scene); stage.setScene(scene);
        toast.setMaxWidth(620); toast.setMaxHeight(Region.USE_PREF_SIZE); toast.setVisible(false);
        toast.managedProperty().bind(toast.visibleProperty()); toast.setMouseTransparent(true);
        StackPane.setAlignment(toast, Pos.TOP_CENTER); StackPane.setMargin(toast,new Insets(16));
        toastLifetime.setOnFinished(e -> toast.setVisible(false));
        controller.message = text -> {
            toast.setText(text); toast.setVisible(true); toast.toFront(); toastLifetime.playFromStart();
        };
        controller.rejection = text -> { controller.message.accept(text); if(editor!=null&&controller.vm.inEditor.get())editor.reject(); };
        controller.explainResult = json -> EditorDialogs.text(stage,"MongoDB executionStats · current prefix / spirit",json);
        controller.vm.inEditor.addListener((o,a,b) -> showScreen());
        controller.vm.connected.addListener((o,a,b) -> showScreen());
        controller.vm.startupError.addListener((o,a,b) -> { if (!controller.vm.connected.get()) showScreen(); });
        showScreen();
        stage.show();
        stage.setX(available.getMinX()+Math.max(0,(available.getWidth()-stage.getWidth())/2));
        stage.setY(available.getMinY()+Math.max(0,(available.getHeight()-stage.getHeight())/2));
        polling.setCycleCount(Animation.INDEFINITE); polling.play(); controller.connect();
    }

    /**
     * Switches between the startup, Grove Hall, and editor views.
     */
    private void showScreen() {
        var vm=controller.vm;
        if (!vm.connected.get()) {
            Label title=Theme.label(vm.startupError.get().isEmpty()?"Opening your meadow…":"The meadow is out of reach", "screen-title");
            VBox card=Theme.card(Theme.label("whimkin","wordmark"),title);
            card.setMaxWidth(540); card.setMaxHeight(Region.USE_PREF_SIZE); card.setAlignment(Pos.CENTER);
            if(vm.startupError.get().isEmpty())card.getChildren().add(new ProgressIndicator());
            else card.getChildren().addAll(Theme.label(vm.startupError.get(),"muted"),
                    Theme.label("Start MongoDB and Redis, then try again. Your saved groves stay in MongoDB.","muted"),
                    new HBox(12,Theme.button("Retry",controller::connect,"primary"),Theme.button("Quit",Platform::exit)));
            root.getChildren().setAll(card,toast);
        } else if(vm.inEditor.get()) {
            if(editor==null)editor=new EditorView(controller);else editor.resetFilters();
            root.getChildren().setAll(editor,toast);
        } else {
            if(hall==null)hall=new GroveHallView(controller);root.getChildren().setAll(hall,toast);
        }
    }

    /**
     * Stops inspection polling and closes the backend controller.
     */
    @Override
    public void stop() {
        polling.stop(); toastLifetime.stop();
        controller.close();
    }
}
