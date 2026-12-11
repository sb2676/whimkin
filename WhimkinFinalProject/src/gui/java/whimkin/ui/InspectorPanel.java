package whimkin.ui;

import javafx.geometry.*;
import javafx.scene.control.*;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.*;
import javafx.util.StringConverter;
import org.bson.types.ObjectId;
import whimkin.model.*;

final class InspectorPanel extends VBox {
    private final EditorController controller;
    private final EditorViewModel vm;
    InspectorPanel(EditorController controller) {
        super(12); this.controller=controller;vm=controller.vm;getStyleClass().add("inspector-content");
        vm.snapshot.addListener((o,a,b)->render());vm.selection.addListener((o,a,b)->render());
        vm.busy.addListener((o,a,b)->setDisable(b));render();
    }
    private void render() {
        getChildren().clear();if(vm.state()==null)return;
        getChildren().add(Theme.label("Inspector","eyebrow"));
        Label error=Theme.label("","form-error");error.textProperty().bind(vm.fieldError);error.managedProperty().bind(vm.fieldError.isNotEmpty());error.visibleProperty().bind(error.managedProperty());getChildren().add(error);
        Creature c=vm.creature(vm.selection.get());House h=vm.house(vm.selection.get());
        if(c!=null)creature(c);else if(h!=null)house(h);else dashboard();
    }
    private void dashboard() {
        var stats=vm.snapshot.get().stats();
        getChildren().add(Theme.label("A happy little grove","panel-title"));
        long total=stats.creatureTotal();
        for(SpiritType type:SpiritType.values()) {
            long count=stats.creatureCountsByType().getOrDefault(type,0L);
            ProgressBar bar=new ProgressBar(total==0?0:(double)count/total);bar.setMaxWidth(Double.MAX_VALUE);bar.setStyle("-fx-accent: "+Theme.tint(type)+";");
            getChildren().add(new VBox(4,new Label(Theme.emblem(type)+" "+Theme.typeName(type)+" · "+count),bar));
        }
        getChildren().add(Theme.label(total+" Whimkins · "+stats.houseCount()+" houses\n"+stats.emptyTileCount(vm.state().grove().width(),vm.state().grove().height())+
                " empty tiles · "+stats.vacantCapacity()+" free resident spots","muted"));
        for(House h:vm.state().houses()) {
            Button row=Theme.button(h.name()+"   "+"●".repeat(h.residentIds().size())+"○".repeat(2-h.residentIds().size())+"   "+h.residentIds().size()+"/2",()->vm.selection.set(h.id()));
            row.setMaxWidth(Double.MAX_VALUE);getChildren().add(row);
        }
    }
    private void creature(Creature c) {
        getChildren().add(Theme.label(c.name(),"panel-title"));
        CreatureForm form=new CreatureForm();form.set(c);
        Label tile=Theme.label("Tile "+EditorViewModel.tile(c.position())+" · Alt + arrows in the grid to move","muted");
        House home=vm.home(c.id());
        HBox homeRow=new HBox(8,Theme.label(home==null?"No home yet":"Home · "+home.name(),"muted"));
        if(home!=null){Button unassign=Theme.button("×",()->controller.unassign(home.id(),c.id()));unassign.setAccessibleText("Unassign "+c.name());homeRow.getChildren().add(unassign);}
        Button save=Theme.button("Save changes",()->controller.editCreature(c.id(),form.name.getText(),form.type.getValue(),form.appearance()),"primary");
        VBox editing=new VBox(8,form,homeRow,save,Theme.button("Remove Whimkin",()->removeSelected(),"danger"));bindEditing(editing);
        getChildren().addAll(tile,editing);
    }
    private void house(House h) {
        Label title = Theme.label(h.name(), "panel-title");
        title.setWrapText(false);
        HBox heading = new HBox(8, title, Theme.spacer(), Theme.label("Tile " + EditorViewModel.tile(h.position()), "muted"));
        heading.setAlignment(Pos.CENTER_LEFT);
        getChildren().add(heading);
        TextField name=new TextField(h.name());name.setAccessibleText("Selected house name");
        ComboBox<Creature> choices=new ComboBox<>();choices.getItems().setAll(vm.state().creatures());choices.setMaxWidth(Double.MAX_VALUE);choices.setPromptText("Choose a Whimkin…");choices.setAccessibleText("Resident to assign");
        choices.setMinWidth(0);
        choices.setConverter(new StringConverter<>(){public String toString(Creature c){return c==null?"":c.name();}public Creature fromString(String s){return null;}});
        Button assign=Theme.button("Assign resident",()->{if(choices.getValue()!=null)controller.assign(h.id(),choices.getValue().id());});assign.disableProperty().bind(choices.valueProperty().isNull());
        HBox assignment = new HBox(8, choices, assign);
        HBox.setHgrow(choices, Priority.ALWAYS);
        VBox editing=new VBox(8,Theme.label("Residents ("+h.residentIds().size()+"/"+h.capacity()+")","panel-title"),assignment,
                Theme.label("Drop a Whimkin into a slot or choose one above. Residents keep their own tiles.","muted"));
        for(int i=0;i<2;i++) {
            ObjectId resident=i<h.residentIds().size()?h.residentIds().get(i):null;
            Creature creature=resident==null?null:vm.creature(resident);
            VBox slot=new VBox(4);slot.getStyleClass().add("resident-slot");slot.setMinHeight(54);
            if(creature==null)slot.getChildren().add(Theme.label("+ Drop a resident","muted"));
            else {
                Button show=Theme.button(creature.name(),()->vm.selection.set(creature.id()));
                Button unassign=Theme.button("×",()->controller.unassign(h.id(),creature.id()));unassign.setAccessibleText("Unassign "+creature.name());
                slot.getChildren().add(new HBox(8,show,Theme.spacer(),unassign));
            }
            slot.setOnDragOver(e->{String payload=DragSupport.payload(e.getDragboard());if(vm.writable()&&payload!=null&&payload.startsWith("creature:")){
                e.acceptTransferModes(TransferMode.COPY_OR_MOVE);slot.getStyleClass().add("slot-hover");e.consume();}});
            slot.setOnDragExited(e->slot.getStyleClass().removeAll("slot-hover"));
            slot.setOnDragDropped(e->{String payload=DragSupport.payload(e.getDragboard());boolean accepted=vm.writable()&&payload!=null&&payload.startsWith("creature:");
                if(accepted){controller.assign(h.id(),new ObjectId(payload.substring(9)));Theme.pulse(slot);}slot.getStyleClass().removeAll("slot-hover");e.setDropCompleted(accepted);e.consume();});
            editing.getChildren().add(slot);
        }
        editing.getChildren().addAll(new Separator(),name,
                Theme.button("Rename house",()->controller.renameHouse(h.id(),name.getText()),"primary"),
                Theme.button("Remove house",this::removeSelected,"danger"));
        bindEditing(editing);getChildren().add(editing);
    }
    private void bindEditing(VBox editing) {
        editing.disableProperty().bind(javafx.beans.binding.Bindings.createBooleanBinding(()->!vm.writable(),vm.busy,vm.snapshot));
    }
    void removeSelected() {
        if(!vm.writable()||vm.selection.get()==null)return;
        Creature c=vm.creature(vm.selection.get());House h=vm.house(vm.selection.get());if(c==null&&h==null)return;
        String name=c==null?h.name():c.name();
        if(EditorDialogs.confirm(getScene().getWindow(),"Remove “"+name+"”?",c==null?"This cottage will be permanently deleted. Residents will remain on their tiles and become unassigned.":"This removes the Whimkin and its house assignment.","Remove"))controller.remove(vm.selection.get());
    }
}
