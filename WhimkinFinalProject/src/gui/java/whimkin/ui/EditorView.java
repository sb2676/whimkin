package whimkin.ui;

import javafx.animation.*;
import javafx.geometry.*;
import javafx.scene.control.*;
import javafx.scene.input.*;
import javafx.scene.layout.*;
import javafx.util.Duration;
import whimkin.model.*;

/**
 * Grove editor layout containing the meadow, creator rail, inspector, and editing controls.
 */
final class EditorView extends BorderPane {
    private final EditorController controller;
    private final EditorViewModel vm;
    private final Label status=new Label();
    private final Label size=Theme.label("","chip");
    private final Button name=new Button(),undo;
    private final HBox banner=new HBox(12);
    private final TextField search=new TextField();
    private final ComboBox<SpiritType> type=new ComboBox<>();
    private final CheckBox unassigned=new CheckBox("Unassigned only");
    private boolean resetting;
    final GridView grid;
    /**
     * Builds the editor and wires its controls to the controller and view model.
     *
     * @param controller controller for the current editor
     */
    EditorView(EditorController controller) {
        this.controller=controller;vm=controller.vm;
        CreatorPanel creator=new CreatorPanel(controller);grid=new GridView(controller,creator);
        InspectorPanel inspector=new InspectorPanel(controller,creator.whimkinsSection);UnderTheHoodPanel hood=new UnderTheHoodPanel(controller);
        name.getStyleClass().add("grove-name");name.setOnAction(e->EditorDialogs.rename(getScene().getWindow(),"Rename grove",vm.state().grove().name(),n->controller.renameGrove(vm.groveId(),n)));
        undo=Theme.button("Undo Last Placement",controller::undo);
        undo.setAccessibleText("Undo last cottage placement. Control Z.");
        undo.setTooltip(new Tooltip("Remove the most recently placed cottage if it is empty and still at its placement tile."));
        ProgressIndicator spinner=new ProgressIndicator();spinner.setPrefSize(22,22);spinner.visibleProperty().bind(vm.busy);spinner.managedProperty().bind(spinner.visibleProperty());
        Button back=Theme.button("‹ Groves",controller::hall);back.disableProperty().bind(vm.busy);
        size.setId("grove-size");
        HBox top=new HBox(12,back,name,size,status,Theme.spacer(),spinner,undo);top.setAlignment(Pos.CENTER_LEFT);
        search.setId("search-prefix");search.setPromptText("Search name prefix…");search.setPrefWidth(200);search.setAccessibleText("Search literal case-sensitive name prefix");
        type.getItems().add(null);type.getItems().addAll(SpiritType.values());type.setPromptText("All spirits");type.setAccessibleText("Filter spirit type");
        type.setConverter(new javafx.util.StringConverter<>(){
            /**
             * Formats a spirit filter option, including the all-spirits choice.
             *
             * @param t spirit type to display
             * @return the formatted text
             */
            public String toString(SpiritType t){return t==null?"All spirits":Theme.emblem(t)+" "+Theme.typeName(t);}
            /**
             * Returns no selection because the spirit filter accepts only existing choices.
             *
             * @param s text from the selector
             * @return {@code null} because free-form input is unsupported
             */
            public SpiritType fromString(String s){return null;}
        });
        PauseTransition debounce=new PauseTransition(Duration.millis(280));debounce.setOnFinished(e->controller.filter(search.getText(),type.getValue(),unassigned.isSelected()));
        search.textProperty().addListener((o,a,b)->{if(!resetting)debounce.playFromStart();});
        type.valueProperty().addListener((o,a,b)->{if(!resetting)controller.filter(search.getText(),b,unassigned.isSelected());});
        unassigned.setOnAction(e->controller.filter(search.getText(),type.getValue(),unassigned.isSelected()));
        HBox filters=new HBox(12,search,type,unassigned,Theme.spacer(),Theme.button("Refresh",controller::refresh),Theme.button("Keyboard help",this::help));filters.setAlignment(Pos.CENTER_LEFT);filters.disableProperty().bind(vm.busy);
        banner.getStyleClass().add("recovery-banner");banner.setAlignment(Pos.CENTER_LEFT);
        Button recover=Theme.button("Rebuild Redis Grid",()->controller.recover(vm.groveId()),"primary");recover.disableProperty().bind(vm.busy);
        banner.getChildren().addAll(Theme.label("! This grove is read-only. Rebuild the Redis grid from saved grove data to resume editing.","muted"),Theme.spacer(),recover);
        VBox header=new VBox(12,top,filters,banner);header.getStyleClass().add("editor-header");setTop(header);
        ScrollPane left=new ScrollPane(creator);left.setFitToWidth(true);left.setPrefWidth(300);left.setMinWidth(300);left.setMaxWidth(300);left.getStyleClass().add("left-rail");
        ScrollPane inspectScroll=new ScrollPane(inspector);inspectScroll.setFitToWidth(true);inspectScroll.setMinHeight(90);VBox.setVgrow(inspectScroll,Priority.ALWAYS);
        TitledPane databaseDrawer=new TitledPane("Under the Hood",hood);
        databaseDrawer.setId("database-drawer");databaseDrawer.getStyleClass().add("database-drawer");
        databaseDrawer.setAnimated(false);databaseDrawer.setExpanded(false);
        databaseDrawer.setAccessibleText("Under the Hood. Expand for database status, operation log and demo tools.");
        VBox right=new VBox(inspectScroll,databaseDrawer);right.setPrefWidth(340);right.setMinWidth(340);right.setMaxWidth(340);right.getStyleClass().add("right-rail");
        setLeft(left);setCenter(grid);setRight(right);
        Label activity=Theme.label("","muted");activity.textProperty().bind(vm.activity);activity.setPadding(new Insets(8,16,8,16));setBottom(activity);
        vm.snapshot.addListener((o,a,b)->update());vm.busy.addListener((o,a,b)->update());
        addEventFilter(KeyEvent.KEY_PRESSED,e->{
            if(e.getCode()==KeyCode.ESCAPE){vm.selection.set(null);e.consume();}
            else if(e.isControlDown()&&e.getCode()==KeyCode.Z&&!(e.getTarget() instanceof TextInputControl)){if(vm.undoEnabled())controller.undo();e.consume();}
            else if(e.getCode()==KeyCode.DELETE&&!(e.getTarget() instanceof TextInputControl)){inspector.removeSelected();e.consume();}
        });
        update();
    }
    /**
     * Resets the visible filter controls without issuing a filter request.
     */
    void resetFilters() {
        resetting=true;search.clear();type.setValue(null);unassigned.setSelected(false);resetting=false;
    }
    /**
     * Highlights the grid and inspector after a rejected edit.
     */
    void reject() {grid.reject();Theme.shake(lookup(".inspector-content"));}
    /**
     * Updates grove status, edit permissions, and undo availability from the current snapshot.
     */
    private void update() {
        undo.setDisable(!vm.undoEnabled());
        var snapshot=vm.snapshot.get();if(snapshot==null)return;name.setText(snapshot.state().grove().name()+" ✎");
        size.setText(snapshot.state().grove().width()+" × "+snapshot.state().grove().height());
        name.setDisable(!vm.writable());status.setText(snapshot.recovering()?"! RECOVERING":"✓ READY");
        status.getStyleClass().setAll(snapshot.recovering()?"chip-warn":"chip-ok");
        banner.setVisible(snapshot.recovering());banner.setManaged(snapshot.recovering());
    }
    /**
     * Shows keyboard shortcuts and directions for editing the meadow.
     */
    private void help() {
        EditorDialogs.text(getScene().getWindow(),"Keyboard & meadow guide","Tab: move between controls\nGrid arrows: move the tile cursor\nEnter in grid: select the object\nAlt + arrows in grid: move selected object\nDelete: remove selected object (confirmation)\nEscape: clear selection or cancel a drag\nCtrl + Z: Undo Last Placement when enabled (outside text fields)\nCtrl + wheel / zoom slider: zoom\nScrollbars / drag background: pan\n\nUse Place on tile / Place house on tile to create without dragging.\nSelect a house, choose a Whimkin, then Assign resident.\nA creature dropped on a house tile is a collision. Use the resident slots instead.\nSearch is a literal, case-sensitive prefix answered by MongoDB.");
    }
}
