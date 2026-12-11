package whimkin.ui;

import java.util.function.Supplier;
import javafx.scene.Node;
import javafx.scene.input.*;

/**
 * Encodes editor drag tokens on the JavaFX dragboard.
 */
final class DragSupport {
    static final DataFormat FORMAT = new DataFormat("application/x-whimkin-object");
    /**
     * Prevents instantiation of this utility class.
     */
    private DragSupport() { }
    /**
     * Registers a node as a drag source while grove edits are allowed.
     *
     * @param node JavaFX node to configure or animate
     * @param vm view model shared by the editor and controller
     * @param payload editor drag token
     */
    static void source(Node node, EditorViewModel vm, Supplier<String> payload) {
        node.setOnDragDetected(e -> {
            if (!vm.writable()) return;
            ClipboardContent content = new ClipboardContent(); content.put(FORMAT,payload.get());
            var board=node.startDragAndDrop(TransferMode.COPY_OR_MOVE); board.setContent(content);
            node.setOpacity(.4); node.setScaleX(1.08); node.setScaleY(1.08); e.consume();
        });
        node.setOnDragDone(e -> { node.setOpacity(1); node.setScaleX(1); node.setScaleY(1); });
    }
    /**
     * Reads an editor drag token when the dragboard contains the expected format.
     *
     * @param board dragboard to inspect
     * @return the editor token, or {@code null} if the format is absent
     */
    static String payload(Dragboard board) { return board.hasContent(FORMAT)?(String)board.getContent(FORMAT):null; }
}
