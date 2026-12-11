package whimkin.ui;

import javafx.geometry.*;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.*;
import javafx.util.StringConverter;
import org.bson.types.ObjectId;
import whimkin.model.*;

/**
 * Details and editing controls for the selected Whimkin or cottage.
 */
final class InspectorPanel extends VBox {
    private final EditorController controller;
    private final EditorViewModel vm;
    private final Node whimkinsSection;
    /**
     * Wires the inspector to the active editor state and selection.
     *
     * @param controller controller for the current editor
     * @param whimkinsSection node containing the Whimkin roster
     */
    InspectorPanel(EditorController controller,Node whimkinsSection) {
        super(12); this.controller=controller;vm=controller.vm;getStyleClass().add("inspector-content");
        this.whimkinsSection=whimkinsSection;
        vm.snapshot.addListener((o,a,b)->render());vm.selection.addListener((o,a,b)->render());
        vm.busy.addListener((o,a,b)->setDisable(b));render();
    }
    /**
     * Shows the selected object's details or the grove overview.
     */
    private void render() {
        getChildren().clear();if(vm.state()==null)return;
        getChildren().add(Theme.label("Inspector","eyebrow"));
        Label error=Theme.label("","form-error");error.textProperty().bind(vm.fieldError);error.managedProperty().bind(vm.fieldError.isNotEmpty());error.visibleProperty().bind(error.managedProperty());getChildren().add(error);
        Creature c=vm.creature(vm.selection.get());House h=vm.house(vm.selection.get());
        if(c!=null)creature(c);else if(h!=null)house(h);else dashboard();
        getChildren().add(whimkinsSection);
    }
    /**
     * Shows introductory text and shortcuts to the grove's cottages.
     */
    private void dashboard() {
        getChildren().add(header(vm.state().grove().name(),"Select a Whimkin or cottage to view its details.",new HouseNode(0,40),null));
        if(!vm.state().houses().isEmpty())getChildren().add(Theme.label("Cottages","inspector-section-title"));
        for(House h:vm.state().houses()) {
            Button row=Theme.button("",()->vm.selection.set(h.id()),"inspector-house-row");
            Label name=Theme.label(h.name(),"creature-name");name.setWrapText(false);name.setMinWidth(0);name.setMaxWidth(Double.MAX_VALUE);
            Label occupancy=Theme.label(h.residentIds().size()+" of 2 residents","creature-home");occupancy.setWrapText(false);
            VBox text=new VBox(3,name,occupancy);text.setMinWidth(0);HBox.setHgrow(text,Priority.ALWAYS);
            HBox content=new HBox(10,avatar(new HouseNode(h.residentIds().size(),32),40),text);content.setMinWidth(0);content.setPrefHeight(40);content.setAlignment(Pos.CENTER_LEFT);content.prefWidthProperty().bind(row.widthProperty().subtract(24));
            row.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);row.setMinWidth(0);row.setMinHeight(64);row.setPrefHeight(64);row.setMaxHeight(64);
            row.setGraphic(content);row.setAccessibleText(h.name()+", "+h.residentIds().size()+" of 2 residents");
            row.setMaxWidth(Double.MAX_VALUE);getChildren().add(row);
        }
    }
    /**
     * Shows the selected Whimkin's appearance, position, and residency controls.
     *
     * @param c creature record to use
     */
    private void creature(Creature c) {
        getChildren().add(header(c.name(),"Tile "+EditorViewModel.tile(c.position()),new CreatureNode(c.appearance(),c.spiritType(),40),c.spiritType()));
        CreatureForm form=new CreatureForm();form.set(c);
        House home=vm.home(c.id());
        Label homeName=Theme.label(home==null?"No home yet":home.name(),"creature-name");
        VBox homeText=new VBox(3,Theme.label("HOME","eyebrow"),homeName);HBox.setHgrow(homeText,Priority.ALWAYS);
        HBox homeRow=new HBox(8,homeText);homeRow.setAlignment(Pos.CENTER_LEFT);
        if(home!=null){Button unassign=Theme.button("×",()->controller.unassign(home.id(),c.id()),"inspector-icon-button");unassign.setAccessibleText("Unassign "+c.name());unassign.setTooltip(new Tooltip("Unassign from "+home.name()));homeRow.getChildren().add(unassign);}
        Button save=Theme.button("Save changes",()->controller.editCreature(c.id(),form.name.getText(),form.type.getValue(),form.appearance()),"primary");
        save.setMaxWidth(Double.MAX_VALUE);
        Button remove=Theme.button("Remove Whimkin",this::removeSelected,"danger");remove.setMaxWidth(Double.MAX_VALUE);
        VBox editing=new VBox(12,card(Theme.label("Appearance & name","inspector-section-title"),form,save),card(homeRow),remove);bindEditing(editing);
        getChildren().addAll(editing,Theme.label("Alt + arrows in the grid to move this friend.","muted"));
    }
    /**
     * Shows cottage details, resident slots, and management controls.
     *
     * @param h cottage record to use
     */
    private void house(House h) {
        getChildren().add(header(h.name(),"Tile "+EditorViewModel.tile(h.position())+" · "+h.residentIds().size()+" of 2 residents",new HouseNode(h.residentIds().size(),40),null));
        TextField name=new TextField(h.name());name.setAccessibleText("Selected house name");
        ComboBox<Creature> choices=new ComboBox<>();choices.getItems().setAll(vm.state().creatures());choices.setMaxWidth(Double.MAX_VALUE);choices.setPromptText("Choose a Whimkin…");choices.setAccessibleText("Resident to assign");
        choices.setMinWidth(0);
        choices.setConverter(new StringConverter<>(){
            /**
             * Displays a creature's name in the resident selector.
             *
             * @param c creature record to use
             * @return the formatted text
             */
            public String toString(Creature c){return c==null?"":c.name();}
            /**
             * Returns no selection because the resident selector accepts only existing creatures.
             *
             * @param s text from the selector
             * @return {@code null} because free-form input is unsupported
             */
            public Creature fromString(String s){return null;}
        });
        Button assign=Theme.button("Assign resident",()->{if(choices.getValue()!=null)controller.assign(h.id(),choices.getValue().id());});assign.disableProperty().bind(choices.valueProperty().isNull());
        assign.setMaxWidth(Double.MAX_VALUE);assign.getStyleClass().add("primary");
        VBox residents=card(new HBox(8,Theme.label("Residents","inspector-section-title"),Theme.spacer(),Theme.label(h.residentIds().size()+" / 2","chip")),
                Theme.label("Drop a Whimkin into a slot to give it a home.","muted"));
        VBox editing=new VBox(12,residents);
        for(int i=0;i<2;i++) {
            ObjectId resident=i<h.residentIds().size()?h.residentIds().get(i):null;
            Creature creature=resident==null?null:vm.creature(resident);
            VBox slot=new VBox(4);slot.getStyleClass().addAll("resident-slot","inspector-resident-slot");slot.setMinHeight(60);
            if(creature==null){
                Label plus=Theme.label("+","inspector-slot-plus");
                HBox empty=new HBox(10,plus,new VBox(3,Theme.label("Room for a friend","creature-name"),Theme.label("Drop a Whimkin here","creature-home")));empty.setAlignment(Pos.CENTER_LEFT);slot.getChildren().add(empty);
            }
            else {
                slot.getStyleClass().add("filled-resident-slot");
                Button show=Theme.button("",()->vm.selection.set(creature.id()),"resident-profile");show.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);show.setMinWidth(0);show.setMaxWidth(Double.MAX_VALUE);show.setPrefHeight(42);HBox.setHgrow(show,Priority.ALWAYS);
                Label nameLabel=Theme.label(creature.name(),"creature-name");nameLabel.setWrapText(false);nameLabel.setMinWidth(0);nameLabel.setMaxWidth(Double.MAX_VALUE);
                VBox text=new VBox(3,nameLabel,spiritBadge(creature.spiritType()));text.setMinWidth(0);HBox.setHgrow(text,Priority.ALWAYS);
                HBox profile=new HBox(8,avatar(new CreatureNode(creature.appearance(),creature.spiritType(),30),36),text);profile.setAlignment(Pos.CENTER_LEFT);profile.prefWidthProperty().bind(show.widthProperty().subtract(8));show.setGraphic(profile);show.setAccessibleText("Inspect "+creature.name());
                Button unassign=Theme.button("×",()->controller.unassign(h.id(),creature.id()),"inspector-icon-button");unassign.setAccessibleText("Unassign "+creature.name());unassign.setTooltip(new Tooltip("Unassign "+creature.name()));
                HBox row=new HBox(4,show,unassign);row.setAlignment(Pos.CENTER_LEFT);slot.getChildren().add(row);
            }
            slot.setOnDragOver(e->{String payload=DragSupport.payload(e.getDragboard());if(vm.writable()&&payload!=null&&payload.startsWith("creature:")){
                e.acceptTransferModes(TransferMode.COPY_OR_MOVE);slot.getStyleClass().add("slot-hover");e.consume();}});
            slot.setOnDragExited(e->slot.getStyleClass().removeAll("slot-hover"));
            slot.setOnDragDropped(e->{String payload=DragSupport.payload(e.getDragboard());boolean accepted=vm.writable()&&payload!=null&&payload.startsWith("creature:");
                if(accepted){controller.assign(h.id(),new ObjectId(payload.substring(9)));Theme.pulse(slot);}slot.getStyleClass().removeAll("slot-hover");e.setDropCompleted(accepted);e.consume();});
            residents.getChildren().add(slot);
        }
        residents.getChildren().addAll(choices,assign,Theme.label("Residents keep their own tiles.","muted"));
        Button rename=Theme.button("Rename house",()->controller.renameHouse(h.id(),name.getText()),"primary");rename.setMaxWidth(Double.MAX_VALUE);
        Button remove=Theme.button("Remove house",this::removeSelected,"danger");remove.setMaxWidth(Double.MAX_VALUE);
        editing.getChildren().addAll(card(Theme.label("Cottage name","inspector-section-title"),name,rename),remove);
        bindEditing(editing);getChildren().add(editing);
    }
    /**
     * Wraps inspector content in a styled card.
     *
     * @param children nodes to place in the container
     * @return the configured display card
     */
    private VBox card(Node... children){VBox box=new VBox(10,children);box.getStyleClass().add("inspector-card");return box;}
    /**
     * Creates a centered Whimkin portrait for the inspector.
     *
     * @param art artwork to put in the portrait
     * @param size requested drawing size in pixels
     * @return the configured portrait container
     */
    private StackPane avatar(Node art,double size){StackPane frame=new StackPane(new Group(art));frame.getStyleClass().add("creature-avatar");frame.setMinSize(size,size);frame.setPrefSize(size,size);frame.setMaxSize(size,size);return frame;}
    /**
     * Creates a label for the Whimkin's spirit type.
     *
     * @param type spirit type to query or display
     * @return the configured label
     */
    private Label spiritBadge(SpiritType type){Label badge=Theme.label(Theme.emblem(type)+" "+Theme.typeName(type),"creature-spirit");badge.setWrapText(false);badge.setStyle("-fx-background-color: "+Theme.tint(type)+";");return badge;}
    /**
     * Builds a heading for an inspector section.
     *
     * @param title title to show in the interface
     * @param subtitle secondary text in the heading
     * @param art artwork to put in the portrait
     * @param type spirit type to query or display
     * @return the configured layout container
     */
    private VBox header(String title,String subtitle,Node art,SpiritType type){
        Label name=Theme.label(title,"inspector-profile-name");name.setMinWidth(0);
        VBox text=new VBox(4,name,Theme.label(subtitle,"creature-home"));if(type!=null)text.getChildren().add(spiritBadge(type));
        text.setMinWidth(0);HBox.setHgrow(text,Priority.ALWAYS);
        HBox row=new HBox(12,avatar(art,52),text);row.setAlignment(Pos.CENTER_LEFT);return card(row);
    }
    /**
     * Disables a form while the grove cannot accept edits.
     *
     * @param editing container holding the editable controls
     */
    private void bindEditing(VBox editing) {
        editing.disableProperty().bind(javafx.beans.binding.Bindings.createBooleanBinding(()->!vm.writable(),vm.busy,vm.snapshot));
    }
    /**
     * Confirms removal of the selected object before sending the edit.
     */
    void removeSelected() {
        if(!vm.writable()||vm.selection.get()==null)return;
        Creature c=vm.creature(vm.selection.get());House h=vm.house(vm.selection.get());if(c==null&&h==null)return;
        String name=c==null?h.name():c.name();
        if(EditorDialogs.confirm(getScene().getWindow(),"Remove “"+name+"”?",c==null?"This cottage will be permanently deleted. Residents will remain on their tiles and become unassigned.":"This removes the Whimkin and its house assignment.","Remove"))controller.remove(vm.selection.get());
    }
}
