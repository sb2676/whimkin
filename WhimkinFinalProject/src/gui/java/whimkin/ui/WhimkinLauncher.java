package whimkin.ui;

import javafx.application.Application;

/** Plain launcher for both Maven and classpath launches. */
public final class WhimkinLauncher {
    private WhimkinLauncher() { }

    public static void main(String[] args) {
        Application.launch(WhimkinFxApplication.class, args);
    }
}
