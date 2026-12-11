package whimkin.ui;

import javafx.application.Application;

/** Plain launcher for both Maven and classpath launches. */
public final class WhimkinLauncher {
    /**
     * Prevents instantiation of this utility class.
     */
    private WhimkinLauncher() { }

    /**
     * Starts the desktop editor or runs the database-free runtime check.
     *
     * @param args command-line arguments
     */
    public static void main(String[] args) {
        Application.launch(WhimkinFxApplication.class, args);
    }
}
