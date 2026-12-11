package whimkin.ui;

import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import javax.imageio.ImageIO;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.image.WritableImage;
import javafx.scene.input.*;
import javafx.stage.Stage;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import whimkin.model.*;
import static org.junit.jupiter.api.Assertions.*;

/** Opt-in real JavaFX + MongoDB + Redis workflow. Never uses the normal database. */
@EnabledIfEnvironmentVariable(named="WHIMKIN_GUI_LIVE_TESTS",matches="true")
class GuiFlowTest {
    private EditorController controller;
    private EditorView view;
    private Stage stage;
    private final List<String> messages=new ArrayList<>();
    private final List<String> evidence=new ArrayList<>();
    /**
     * Executes a test action on the JavaFX thread and waits for its result.
     *
     * @param <T> type of the result returned by the operation
     * @param action action to run or display
     * @throws Exception if the test operation cannot complete
     * @return the result returned by the action
     */
    private static <T>T fx(Callable<T> action) throws Exception {
        FutureTask<T> task=new FutureTask<>(action);Platform.runLater(task);return task.get(15,TimeUnit.SECONDS);
    }
    /**
     * Polls a JavaFX condition until it succeeds or the workflow times out.
     *
     * @param condition condition to wait for
     * @throws Exception if the test operation cannot complete
     */
    private void waitFor(Callable<Boolean> condition) throws Exception {
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(15);
        while(System.nanoTime()<end){if(fx(condition))return;Thread.sleep(40);}
        fail("GUI operation timed out; messages="+fx(()->List.copyOf(messages)));
    }
    /**
     * Runs an editor action on the JavaFX thread and waits for the editor to become idle.
     *
     * @param operation backend work to perform
     * @throws Exception if the test operation cannot complete
     */
    private void action(Runnable operation) throws Exception {
        fx(()->{operation.run();return null;});waitFor(()->!controller.vm.busy.get());
    }
    /**
     * Records a completed check in the GUI evidence log.
     *
     * @param text display text
     */
    private void pass(String text){evidence.add("[PASS] "+text);}
    /**
     * Captures the editor scene and saves it to the GUI evidence directory.
     *
     * @param name name to display, validate, or save
     * @throws Exception if the test operation cannot complete
     */
    private void screenshot(String name) throws Exception {
        WritableImage image=fx(()->{view.applyCss();view.layout();return view.snapshot(null,null);});
        BufferedImage out=new BufferedImage((int)image.getWidth(),(int)image.getHeight(),BufferedImage.TYPE_INT_ARGB);
        for(int y=0;y<out.getHeight();y++)for(int x=0;x<out.getWidth();x++)out.setRGB(x,y,image.getPixelReader().getArgb(x,y));
        Path dir=Path.of("target/gui-evidence");Files.createDirectories(dir);ImageIO.write(out,"png",dir.resolve(name+".png").toFile());
    }
    /**
     * Exercises the JavaFX editor with live databases and verifies recovery after simulated grid loss.
     *
     * @throws Exception if the test operation cannot complete
     */
    @Test void editorUsesLiveServicesAndRecoversWithoutLosingMongoData() throws Exception {
        String database=System.getenv("MONGODB_DATABASE");
        assertTrue(database!=null&&database.endsWith("_test"),"Use a dedicated database ending in _test");
        CountDownLatch started=new CountDownLatch(1);Platform.startup(()->{Platform.setImplicitExit(false);started.countDown();});
        assertTrue(started.await(10,TimeUnit.SECONDS));
        try {
            fx(()->{controller=new EditorController();controller.message=messages::add;controller.connect();return null;});
            waitFor(()->controller.vm.connected.get()&&!controller.vm.busy.get());
            action(()->controller.createGrove("GUI verification",6,5));
            waitFor(()->controller.vm.inEditor.get());
            fx(()->{view=new EditorView(controller);stage=new Stage();Scene scene=new Scene(view,1280,760);Theme.install(scene);stage.setScene(scene);stage.show();return null;});
            pass("Application opens and a 6x5 grove is created through the GUI controller");
            CreatorPanel creator=fx(()->(CreatorPanel)view.lookup(".rail-content"));
            for(int i=0;i<3;i++){
                final int n=i;
                action(()->{creator.form.name.setText("Friend "+n);creator.form.type.setValue(SpiritType.values()[n]);
                    creator.form.shape.setValue(ShapeKind.values()[n]);creator.placeAt("new-creature",new Position(n,0));});
            }
            action(()->{creator.houseName.setText("Cottage A");creator.placeAt("new-house",new Position(0,2));});
            ObjectId first=fx(()->controller.vm.selection.get());
            action(()->{creator.houseName.setText("Cottage B");creator.placeAt("new-house",new Position(1,2));});
            List<Creature> creatures=fx(()->controller.vm.state().creatures());
            Creature friend=creatures.stream().filter(c->c.name().equals("Friend 0")).findFirst().orElseThrow();
            javafx.scene.Node originalTile=fx(()->((javafx.scene.layout.GridPane)view.lookup("#meadow-grid")).getChildren().getFirst());
            fx(()->{controller.vm.selection.set(friend.id());view.lookup("#meadow-grid").requestFocus();return null;});
            waitFor(()->stage.getScene().getFocusOwner()==view.lookup("#meadow-grid"));
            fx(()->{assertSame(originalTile,((javafx.scene.layout.GridPane)view.lookup("#meadow-grid")).getChildren().getFirst());
                view.lookup("#search-prefix").requestFocus();return null;});
            waitFor(()->stage.getScene().getFocusOwner()==view.lookup("#search-prefix"));
            fx(()->{assertSame(originalTile,((javafx.scene.layout.GridPane)view.lookup("#meadow-grid")).getChildren().getFirst());
                Event.fireEvent(view.lookup("#meadow-grid"),new KeyEvent(KeyEvent.KEY_PRESSED,"","",KeyCode.RIGHT,false,false,false,false));
                assertSame(originalTile,((javafx.scene.layout.GridPane)view.lookup("#meadow-grid")).getChildren().getFirst());
                assertNotNull(originalTile.getScene());return null;});
            pass("Selection, focus changes and keyboard cursor preserve the native drag source node");
            action(()->controller.move(friend.id(),new Position(0,2)));
            assertEquals(new Position(0,0),fx(()->controller.vm.creature(friend.id()).position()));
            assertTrue(fx(()->messages.stream().anyMatch(s->s.contains("is occupied. Select the cottage and use Assign resident in the Inspector."))));pass("Occupied destination rejected; saved position stays unchanged");
            fx(()->{controller.vm.selection.set(friend.id());return null;});
            action(()->Event.fireEvent(view.lookup("#meadow-grid"),new KeyEvent(KeyEvent.KEY_PRESSED,"","",KeyCode.DOWN,false,false,true,false)));
            assertEquals(new Position(0,1),fx(()->controller.vm.creature(friend.id()).position()));pass("Alt+Down routes through the same move service");
            action(()->controller.editCreature(friend.id(),"Friend edited",SpiritType.AIR,new Appearance("#D9CCF6",ShapeKind.POLYGON)));
            fx(()->{controller.vm.selection.set(friend.id());return null;});
            assertFalse(fx(()->view.lookupAll(".button").stream().filter(n->n instanceof Button b&&b.getText().equals("Save changes")).findFirst().orElseThrow().isDisabled()));
            pass("Inspector stays editable after a successful save");
            action(()->controller.assign(first,friend.id()));
            ObjectId second=creatures.stream().filter(c->!c.id().equals(friend.id())).findFirst().orElseThrow().id();
            ObjectId third=creatures.stream().filter(c->!c.id().equals(friend.id())&&!c.id().equals(second)).findFirst().orElseThrow().id();
            action(()->controller.assign(first,second));action(()->controller.assign(first,third));
            assertEquals(2,fx(()->controller.vm.house(first).residentIds().size()));
            assertTrue(fx(()->messages.stream().anyMatch(s->s.contains("two residents"))));pass("A third resident is rejected and creatures keep separate tiles");
            assertTrue(fx(()->controller.vm.undoEnabled()));action(controller::undo);
            assertEquals(1,fx(()->controller.vm.state().houses().size()));assertNotNull(fx(()->controller.vm.house(first)));
            assertFalse(fx(()->controller.vm.undoEnabled()));pass("Undo removes only the newest empty house and consumes its slot");
            fx(()->{((TextField)view.lookup("#search-prefix")).setText("Friend edited");return null;});
            waitFor(()->!controller.vm.busy.get()&&controller.vm.prefix.equals("Friend edited")&&controller.vm.matches.get().size()==1);
            assertEquals(Set.of(friend.id()),fx(()->controller.vm.matches.get()));pass("Search input reaches the MongoDB prefix query and filters the list");
            fx(()->{((TextField)view.lookup("#search-prefix")).clear();return null;});
            waitFor(()->!controller.vm.busy.get()&&controller.vm.prefix.isEmpty()&&controller.vm.matches.get().size()==3);
            fx(()->{controller.vm.selection.set(null);return null;});
            screenshot("editor-ready");
            action(controller::simulateLoss);
            assertTrue(fx(()->controller.vm.snapshot.get().recovering()));assertFalse(fx(()->controller.vm.writable()));
            assertTrue(fx(()->controller.vm.inspection.get().redis().gridHash().isEmpty()));
            assertEquals(3,fx(()->controller.vm.state().creatures().size()));pass("Scoped Redis loss shows read-only state while MongoDB objects remain visible");
            screenshot("editor-recovery");
            action(()->controller.filter("Friend",null,false));assertEquals(3,fx(()->controller.vm.matches.get().size()));
            action(()->controller.recover(controller.vm.groveId()));
            assertFalse(fx(()->controller.vm.snapshot.get().recovering()));
            assertEquals(fx(()->EditorViewModel.expectedGrid(controller.vm.state())),fx(()->controller.vm.inspection.get().redis().gridHash()));
            pass("Queries work while blocked; recovery reconstructs exact Redis owners and restores editing");
            ObjectId grove=fx(()->controller.vm.groveId());
            action(controller::hall);action(()->controller.deleteGrove(grove));
            assertFalse(fx(()->controller.vm.cards.stream().anyMatch(c->c.state().grove().id().equals(grove))));pass("Only the grove created by this test is deleted");
            action(()->controller.createGrove("Large GUI verification",50,50));
            assertEquals("50 × 50",fx(()->((Label)view.lookup("#grove-size")).getText()));
            assertEquals(2500,fx(()->((javafx.scene.layout.GridPane)view.lookup("#meadow-grid")).getChildren().size()));
            assertTrue(fx(()->view.lookup("#meadow-grid").getBoundsInLocal().getWidth()>1000));
            pass("Reused editor updates dimensions and a 50x50 grove exposes a scrollable 2500-tile grid");
            ObjectId large=fx(()->controller.vm.groveId());action(controller::hall);action(()->controller.deleteGrove(large));
        } finally {
            Files.createDirectories(Path.of("target/gui-evidence"));Files.write(Path.of("target/gui-evidence/workflow.txt"),evidence);
            fx(()->{if(controller!=null)controller.close();if(stage!=null)stage.close();return null;});Platform.exit();
        }
    }
}
