package whimkin.ui;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.stage.Stage;

/** Runtime scaffold only; the editor screens are the next implementation step. */
public final class WhimkinFxApplication extends Application {
    private final EditorController controller = new EditorController();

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
        stage.setTitle("Whimkin");
        stage.setScene(new Scene(new Label("Whimkin runtime is ready. Editor implementation is next."), 480, 120));
        stage.show();
    }

    @Override
    public void stop() {
        controller.close();
    }
}
