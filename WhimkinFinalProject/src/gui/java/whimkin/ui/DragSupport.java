package whimkin.ui;

import java.util.function.Supplier;
import javafx.scene.Node;
import javafx.scene.input.*;

final class DragSupport {
    static final DataFormat FORMAT = new DataFormat("application/x-whimkin-object");
    private DragSupport() { }
    static void source(Node node, EditorViewModel vm, Supplier<String> payload) {
        node.setOnDragDetected(e -> {
            if (!vm.writable()) return;
            ClipboardContent content = new ClipboardContent(); content.put(FORMAT,payload.get());
            var board=node.startDragAndDrop(TransferMode.COPY_OR_MOVE); board.setContent(content);
            node.setOpacity(.4); node.setScaleX(1.08); node.setScaleY(1.08); e.consume();
        });
        node.setOnDragDone(e -> { node.setOpacity(1); node.setScaleX(1); node.setScaleY(1); });
    }
    static String payload(Dragboard board) { return board.hasContent(FORMAT)?(String)board.getContent(FORMAT):null; }
}
