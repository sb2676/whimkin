package whimkin.ui;

import java.util.*;
import javafx.geometry.*;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.input.*;
import javafx.scene.layout.*;
import org.bson.types.ObjectId;
import whimkin.model.*;

/**
 * Interactive meadow grid with object selection, native drag and drop, keyboard movement, and zoom.
 */
final class GridView extends BorderPane {
    private final EditorController controller;
    private final EditorViewModel vm;
    private final CreatorPanel creator;
    private final GridPane grid=new GridPane();
    private final Map<Position,StackPane> tiles=new HashMap<>();
    private final ScrollPane scroll=new ScrollPane();
    private final Label coordinates=Theme.label("Hover a tile · arrows to explore","muted");
    private final Slider zoom=new Slider(24,96,64);
    private Position cursor=new Position(0,0);
    private boolean manualZoom;
    /**
     * Builds the scrollable meadow and subscribes to editor changes.
     *
     * @param controller controller for the current editor
     * @param creator panel that handles creation requests
     */
    GridView(EditorController controller,CreatorPanel creator) {
        this.controller=controller; this.vm=controller.vm; this.creator=creator;
        getStyleClass().add("meadow"); setPadding(new Insets(16));
        Label hint=Theme.label("THE MEADOW","eyebrow");
        Label help=Theme.label("Drag to place or move · select a house to add residents","muted");
        VBox heading=new VBox(4,hint,help); BorderPane.setMargin(heading,new Insets(0,0,16,0));setTop(heading);
        grid.setId("meadow-grid");grid.setHgap(2);grid.setVgap(2);grid.setAlignment(Pos.CENTER);grid.setFocusTraversable(true);
        grid.getStyleClass().add("meadow-grid");grid.focusedProperty().addListener((o,a,b)->updateHighlights());
        grid.setAccessibleText("Meadow grid. Arrow keys move the cursor; Enter selects; Alt and arrows move the selected object.");
        StackPane field=new StackPane(grid);field.setPadding(new Insets(16));field.setAlignment(Pos.CENTER);
        scroll.setContent(field);scroll.setFitToHeight(true);scroll.setFitToWidth(true);scroll.setPannable(true); setCenter(scroll);
        zoom.setPrefWidth(110);zoom.setAccessibleText("Tile size");
        HBox footer=new HBox(8,coordinates,Theme.spacer(),new Label("Zoom"),zoom,Theme.button("Fit",()->{manualZoom=false;fit();})); footer.setAlignment(Pos.CENTER_LEFT);
        BorderPane.setMargin(footer,new Insets(12,0,0,0));setBottom(footer);
        zoom.valueProperty().addListener((o,a,b)->render());
        zoom.setOnMousePressed(e->manualZoom=true); zoom.setOnKeyPressed(e->manualZoom=true);
        scroll.viewportBoundsProperty().addListener((o,a,b)->{if(!manualZoom)fit();});
        scroll.addEventFilter(ScrollEvent.SCROLL,e->{if(e.isControlDown()){manualZoom=true;zoom.setValue(zoom.getValue()+Math.signum(e.getDeltaY())*4);e.consume();}});
        vm.snapshot.addListener((o,a,b)->{if(a!=null&&b!=null&&!a.state().grove().id().equals(b.state().grove().id()))manualZoom=false;render();if(!manualZoom)fit();if(a!=null&&b!=null&&a.state().grove().id().equals(b.state().grove().id()))animateChanges(a.state(),b.state());}); vm.matches.addListener((o,a,b)->render());
        vm.selection.addListener((o,a,b)->{if(b!=null){Position p=vm.position(b);if(p!=null){cursor=p;Theme.pulse(tiles.get(p));reveal(p);}}updateHighlights();});
        grid.setOnKeyPressed(this::key);render();
    }
    /**
     * Fits the tiles to the viewport within the permitted zoom range.
     */
    private void fit() {
        if(vm.state()==null)return;var g=vm.state().grove();
        double width=scroll.getViewportBounds().getWidth()-40,height=scroll.getViewportBounds().getHeight()-40;
        if(width<=0||height<=0)return;
        zoom.setValue(Math.max(24,Math.min(64,Math.min(width/g.width(),height/g.height())-2)));
    }
    /**
     * Rebuilds the tiles, object graphics, and input handlers from the current state.
     */
    private void render() {
        grid.getChildren().clear();tiles.clear();if(vm.state()==null)return;
        var state=vm.state();double size=zoom.getValue();
        cursor=new Position(Math.min(cursor.x(),state.grove().width()-1),Math.min(cursor.y(),state.grove().height()-1));
        Map<Position,Creature> creatures=new HashMap<>();state.creatures().forEach(c->creatures.put(c.position(),c));
        Map<Position,House> houses=new HashMap<>();state.houses().forEach(h->houses.put(h.position(),h));
        for(int y=0;y<state.grove().height();y++)for(int x=0;x<state.grove().width();x++) {
            Position p=new Position(x,y); Creature c=creatures.get(p);House h=houses.get(p); ObjectId id=c!=null?c.id():h!=null?h.id():null;
            StackPane tile=new StackPane();tile.setMinSize(size,size);tile.setMaxSize(size,size);tile.setPrefSize(size,size);
            tile.getStyleClass().addAll("tile",(x+y)%2==0?"grass-a":"grass-b");
            if(p.equals(cursor)&&grid.isFocused())tile.getStyleClass().add("cursor-tile");
            if(id!=null&&id.equals(vm.selection.get()))tile.getStyleClass().add("selected-tile");
            if(c!=null){tile.getChildren().add(new CreatureNode(c.appearance(),c.spiritType(),size*.88));if(!vm.matches.get().contains(c.id()))tile.setOpacity(.25);}
            if(h!=null)tile.getChildren().add(new HouseNode(h.residentIds().size(),size*.88));
            if(id!=null&&size>=40){
                Node art=tile.getChildren().getFirst();art.setScaleX(art.getScaleX()*.8);art.setScaleY(art.getScaleY()*.8);art.setTranslateY(art.getTranslateY()-5);
                Label label=Theme.label(c!=null?c.name():h.name(),"tile-name");label.setWrapText(false);label.setMaxWidth(size-4);label.setMouseTransparent(true);StackPane.setAlignment(label,Pos.BOTTOM_CENTER);tile.getChildren().add(label);
            }
            String text=c!=null?c.name()+" · "+Theme.typeName(c.spiritType()):h!=null?h.name()+" · "+h.residentIds().size()+"/2 residents":"Empty tile";
            tile.setAccessibleText(text+" at "+EditorViewModel.tile(p));Tooltip.install(tile,new Tooltip(text+"\nTile "+EditorViewModel.tile(p)));
            tile.setOnMouseEntered(e->coordinates.setText("Tile "+EditorViewModel.tile(p)+" · "+text));
            tile.setOnMouseClicked(e->{cursor=p;vm.selection.set(id);grid.requestFocus();updateHighlights();});
            if(id!=null)DragSupport.source(tile,vm,()->(c!=null?"creature:":"house:")+id.toHexString());
            tile.setOnDragOver(e->{if(vm.writable()&&DragSupport.payload(e.getDragboard())!=null){
                e.acceptTransferModes(TransferMode.COPY_OR_MOVE);tile.getStyleClass().removeAll("drop-valid","drop-occupied");
                tile.getStyleClass().add(id==null?"drop-valid":"drop-occupied");e.consume();}});
            tile.setOnDragExited(e->tile.getStyleClass().removeAll("drop-valid","drop-occupied"));
            tile.setOnDragDropped(e->{String payload=DragSupport.payload(e.getDragboard());boolean accepted=payload!=null&&vm.writable();
                if(accepted){cursor=p;tile.getStyleClass().removeAll("drop-valid","drop-occupied");
                    // Even occupied targets reach the service; hover is only a hint.
                    if(payload.startsWith("new-"))creator.placeAt(payload,p);else controller.move(new ObjectId(payload.substring(payload.indexOf(':')+1)),p);
                    Theme.pulse(tile);
                }e.setDropCompleted(accepted);e.consume();});
            tiles.put(p,tile);grid.add(tile,x,y);
        }
        if(state.creatures().isEmpty()&&state.houses().isEmpty())coordinates.setText("Drag a Whimkin onto the meadow");
    }
    /** Focus, selection and cursor changes must never detach an active mouse/drag target. */
    private void updateHighlights() {
        Position selected=vm.position(vm.selection.get());
        tiles.forEach((position,tile)->{
            tile.getStyleClass().removeAll("cursor-tile","selected-tile");
            if(position.equals(cursor)&&grid.isFocused())tile.getStyleClass().add("cursor-tile");
            if(position.equals(selected))tile.getStyleClass().add("selected-tile");
        });
    }
    /**
     * Animates newly placed, moved, and removed objects between snapshots.
     *
     * @param old previous position or grove snapshot
     * @param current current grove snapshot
     */
    private void animateChanges(whimkin.dto.GroveState old,whimkin.dto.GroveState current){
        if(!Theme.MOTION)return;
        Map<ObjectId,Position> previous=new HashMap<>();old.creatures().forEach(c->previous.put(c.id(),c.position()));old.houses().forEach(h->previous.put(h.id(),h.position()));
        Map<ObjectId,Position> next=new HashMap<>();current.creatures().forEach(c->next.put(c.id(),c.position()));current.houses().forEach(h->next.put(h.id(),h.position()));
        next.forEach((id,p)->{
            Position from=previous.get(id);if(p.equals(from))return;StackPane tile=tiles.get(p);Theme.ring(tile);
            if(tile!=null&&!tile.getChildren().isEmpty()){
                Node art=tile.getChildren().getFirst();
                if(from==null)Theme.pulse(art);else{
                    double tx=art.getTranslateX(),ty=art.getTranslateY();
                    javafx.animation.TranslateTransition glide=new javafx.animation.TranslateTransition(Theme.SOFT,art);
                    glide.setFromX(tx+(from.x()-p.x())*(zoom.getValue()+2));glide.setFromY(ty+(from.y()-p.y())*(zoom.getValue()+2));glide.setToX(tx);glide.setToY(ty);glide.setInterpolator(javafx.animation.Interpolator.EASE_OUT);glide.play();
                }
            }
        });
        for(House h:old.houses())if(!next.containsKey(h.id())){
            StackPane tile=tiles.get(h.position());if(tile==null)continue;HouseNode ghost=new HouseNode(h.residentIds().size(),zoom.getValue()*.88);tile.getChildren().add(ghost);
            javafx.animation.ScaleTransition shrink=new javafx.animation.ScaleTransition(javafx.util.Duration.millis(250),ghost);shrink.setToX(0);shrink.setToY(0);
            javafx.animation.FadeTransition fade=new javafx.animation.FadeTransition(javafx.util.Duration.millis(250),ghost);fade.setToValue(0);
            javafx.animation.ParallelTransition motion=new javafx.animation.ParallelTransition(shrink,fade);motion.setOnFinished(e->{tile.getChildren().remove(ghost);Theme.ring(tile);});motion.play();
        }
    }
    /**
     * Animates the meadow to indicate a rejected action.
     */
    void reject() { Theme.shake(tiles.get(cursor)); }
    /**
     * Scrolls the viewport to bring the indicated tile into view.
     *
     * @param p tile position or collection entry
     */
    private void reveal(Position p) {
        if(p==null)return;var grove=vm.state().grove();
        scroll.setHvalue(grove.width()<2?0:(double)p.x()/(grove.width()-1));
        scroll.setVvalue(grove.height()<2?0:(double)p.y()/(grove.height()-1));
    }
    /**
     * Handles tile navigation, selection, and keyboard moves.
     *
     * @param e keyboard event or exception to handle
     */
    private void key(KeyEvent e) {
        int dx=switch(e.getCode()){case LEFT->-1;case RIGHT->1;default->0;};
        int dy=switch(e.getCode()){case UP->-1;case DOWN->1;default->0;};
        if(dx!=0||dy!=0){
            if(e.isAltDown()&&vm.selection.get()!=null&&vm.writable()){
                Position old=vm.position(vm.selection.get());int x=old.x()+dx,y=old.y()+dy;
                if(x<0||y<0)controller.message.accept("Tile coordinates must be non-negative.");
                else controller.move(vm.selection.get(),new Position(x,y));
            }else{cursor=new Position(Math.max(0,Math.min(vm.state().grove().width()-1,cursor.x()+dx)),Math.max(0,Math.min(vm.state().grove().height()-1,cursor.y()+dy)));updateHighlights();reveal(cursor);coordinates.setText("Tile "+EditorViewModel.tile(cursor));}
            e.consume();
        }else if(e.getCode()==KeyCode.ENTER){
            ObjectId id=vm.state().creatures().stream().filter(c->c.position().equals(cursor)).map(Creature::id).findFirst()
                    .orElseGet(()->vm.state().houses().stream().filter(h->h.position().equals(cursor)).map(House::id).findFirst().orElse(null));
            vm.selection.set(id);e.consume();
        }
    }
}
