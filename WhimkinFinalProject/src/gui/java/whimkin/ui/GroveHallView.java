package whimkin.ui;

import javafx.collections.ListChangeListener;
import javafx.geometry.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.shape.Circle;
import javafx.scene.paint.Color;
import whimkin.model.*;

/**
 * Grove selection screen with minimaps and grove management actions.
 */
final class GroveHallView extends BorderPane {
    private final EditorController controller;
    private final EditorViewModel vm;
    private final TilePane cards = new TilePane(24,24);
    /**
     * Builds the Grove Hall and refreshes its cards when the view model changes.
     *
     * @param controller controller for the current editor
     */
    GroveHallView(EditorController controller) {
        this.controller=controller; vm=controller.vm; getStyleClass().add("hall");
        Label brand = Theme.label("whimkin", "wordmark");
        HBox heading = new HBox(16,brand,Theme.spacer(),Theme.button("Load sample groves",controller::seed),
                Theme.button("+ New grove",()->EditorDialogs.create(getScene().getWindow(),controller),"primary"));
        heading.setAlignment(Pos.CENTER_LEFT); heading.disableProperty().bind(vm.busy);
        VBox header = new VBox(12,heading,Theme.label("A little meadow. A world of possibility.","screen-title"),
                Theme.label("Choose a grove and make room for a few forest friends.","muted")); header.setPadding(new Insets(24,32,24,32)); setTop(header);
        cards.setPrefColumns(3); cards.setAlignment(Pos.TOP_LEFT); cards.setPadding(new Insets(0,32,32,32));
        cards.setTileAlignment(Pos.TOP_LEFT); cards.disableProperty().bind(vm.busy);
        ScrollPane scroll = new ScrollPane(cards); scroll.setFitToWidth(true); setCenter(scroll);
        Label status = new Label(); status.textProperty().bind(vm.activity); status.getStyleClass().add("muted");
        BorderPane.setMargin(status,new Insets(12,32,16,32)); setBottom(status);
        vm.cards.addListener((ListChangeListener<EditorViewModel.Card>)c -> render()); render();
    }
    /**
     * Rebuilds the grove cards and the card for creating a new grove.
     */
    private void render() {
        cards.getChildren().clear();
        for (var card:vm.cards) cards.getChildren().add(card(card));
        VBox add = Theme.card(Theme.label("+", "new-plus"),Theme.label("A new beginning", "panel-title"),
                Theme.label(vm.cards.isEmpty()?"Your meadow is waiting for its first grove.":"Plant another little world.","muted"),
                Theme.button("New grove",()->EditorDialogs.create(getScene().getWindow(),controller),"primary"));
        add.getStyleClass().add("new-grove"); add.setAlignment(Pos.CENTER); add.setPrefSize(272,290); cards.getChildren().add(add);
    }
    /**
     * Builds a grove card with a preview, readiness, and editing actions.
     *
     * @param data input data to validate or render
     * @return the configured display card
     */
    private VBox card(EditorViewModel.Card data) {
        Grove g=data.state().grove();
        Label status = Theme.label(data.recovering()?"! Needs recovery":"✓ Ready",data.recovering()?"chip-warn":"chip-ok");
        MenuItem rename = new MenuItem("Rename"); rename.setDisable(data.recovering());
        rename.setOnAction(e -> EditorDialogs.rename(getScene().getWindow(),"Rename grove",g.name(),name->controller.renameGrove(g.id(),name)));
        MenuItem recover = new MenuItem("Rebuild Redis Grid"); recover.setOnAction(e -> controller.recover(g.id()));
        MenuItem delete = new MenuItem("Delete"); delete.setDisable(data.recovering()); delete.setOnAction(e -> {
            if(EditorDialogs.confirm(getScene().getWindow(),"Delete “"+g.name()+"”?","This removes "+data.stats().creatureTotal()+
                    " Whimkins and "+data.stats().houseCount()+" houses. This cannot be undone.","Delete grove")) controller.deleteGrove(g.id());
        });
        MenuButton menu = new MenuButton("•••",null,rename,recover,delete); menu.setAccessibleText("Actions for "+g.name());
        HBox actions = new HBox(8,Theme.button("Open grove",()->controller.openGrove(g.id()),"primary"),Theme.spacer(),menu);
        VBox box=Theme.card(minimap(data),new HBox(8,Theme.label(g.name(),"panel-title"),Theme.spacer(),status),
                Theme.label(g.width()+" × "+g.height()+" meadow","muted"),
                Theme.label(data.stats().creatureTotal()+" Whimkins · "+data.stats().houseCount()+" houses · "+data.stats().vacantCapacity()+" free spots","muted"),actions);
        box.setPrefWidth(272); box.setMinWidth(272); return box;
    }
    /**
     * Draws a preview of the saved grove's tile layout and occupants.
     *
     * @param data input data to validate or render
     * @return the rendered grove preview
     */
    private Pane minimap(EditorViewModel.Card data) {
        var state=data.state(); double size=Math.min(19,100.0/Math.max(state.grove().width(),state.grove().height()));
        Pane map=new Pane(); map.setPrefSize(236,112); map.setMinHeight(112); map.getStyleClass().add("map-preview");
        double ox=(236-state.grove().width()*(size+1))/2, oy=(112-state.grove().height()*(size+1))/2;
        for(int y=0;y<state.grove().height();y++) for(int x=0;x<state.grove().width();x++) {
            Region tile=new Region(); tile.setManaged(false); tile.getStyleClass().add((x+y)%2==0?"mini-a":"mini-b");
            tile.resizeRelocate(ox+x*(size+1),oy+y*(size+1),size,size); map.getChildren().add(tile);
        }
        for(Creature c:state.creatures()) map.getChildren().add(new Circle(ox+(c.position().x()+.5)*(size+1),oy+(c.position().y()+.5)*(size+1),Math.max(1,size*.32),Color.web(c.appearance().color())));
        for(House h:state.houses()) {
            javafx.scene.shape.Polygon roof=new javafx.scene.shape.Polygon(0.,size*.7,size/2,0.,size,size*.7);
            roof.setFill(Color.web("#B16F69")); roof.relocate(ox+h.position().x()*(size+1),oy+h.position().y()*(size+1)); map.getChildren().add(roof);
        }
        return map;
    }
}
