package whimkin.ui;

import javafx.geometry.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.Group;
import whimkin.model.*;

/**
 * Left editor rail with the creation forms and the filtered roster of Whimkins in the grove.
 */
final class CreatorPanel extends VBox {
    final CreatureForm form=new CreatureForm();
    final TextField houseName=new TextField("Cottage 1");
    private final EditorController controller;
    private final EditorViewModel vm;
    private final VBox list=new VBox(8);
    final VBox whimkinsSection=new VBox(12);
    /**
     * Builds the creator controls and keeps the roster in sync with editor state.
     *
     * @param controller controller for the current editor
     */
    CreatorPanel(EditorController controller) {
        super(12); this.controller=controller; vm=controller.vm; getStyleClass().add("rail-content");
        list.setAlignment(Pos.TOP_LEFT);
        list.setFillWidth(true);
        Label title=Theme.label("Make a Whimkin","panel-title");
        DragSupport.source(form.preview,vm,()->"new-creature");
        Button place=Theme.button("Place on tile…",()->placeDialog(false));
        Label error=Theme.label("","form-error");error.textProperty().bind(vm.fieldError);error.managedProperty().bind(vm.fieldError.isNotEmpty());error.visibleProperty().bind(error.managedProperty());
        VBox maker=new VBox(8,title,form,error,Theme.label("Drag your friend onto the meadow","muted"),place);
        maker.disableProperty().bind(vm.busy.or(javafx.beans.binding.Bindings.createBooleanBinding(()->!vm.writable(),vm.snapshot,vm.busy)));
        houseName.setPromptText("House name"); houseName.setAccessibleText("New house name");
        StackPane token=new StackPane(new HouseNode(0,56)); token.setPrefHeight(62); token.getStyleClass().add("preview");
        token.setAccessibleText("New house. Drag onto a tile or use Place house on tile."); DragSupport.source(token,vm,()->"new-house");
        VBox house=new VBox(8,Theme.label("A place to call home","panel-title"),houseName,token,
                Theme.button("Place house on tile…",()->placeDialog(true)));
        house.disableProperty().bind(maker.disableProperty());
        getChildren().addAll(maker,new Separator(),house);
        whimkinsSection.getChildren().addAll(new Separator(),Theme.label("Whimkins","panel-title"),list);
        vm.snapshot.addListener((o,a,b)->{renderList();if(b!=null&&houseName.getText().matches("Cottage \\d+")){
            int n=1;while(hasHouseName("Cottage "+n))n++;houseName.setText("Cottage "+n);
        }}); vm.matches.addListener((o,a,b)->renderList());
        vm.selection.addListener((o,a,b)->renderList()); renderList();
    }
    /**
     * Checks whether the current grove already contains a cottage with the proposed name.
     *
     * @param name name to display, validate, or save
     * @return {@code true} if a cottage already has the name
     */
    private boolean hasHouseName(String name){return vm.state().houses().stream().anyMatch(h->h.name().equals(name));}
    /**
     * Routes a new Whimkin or cottage token to the corresponding placement action.
     *
     * @param payload editor drag token
     * @param position zero-based tile position
     */
    void placeAt(String payload,Position position) {
        if(payload.equals("new-creature")) controller.placeCreature(form.name.getText(),form.type.getValue(),form.appearance(),position);
        else if(payload.equals("new-house")) { controller.placeHouse(houseName.getText(),position); }
    }
    /**
     * Prompts for tile coordinates to place a Whimkin or a cottage without dragging.
     *
     * @param house cottage record to use
     */
    private void placeDialog(boolean house) {
        Dialog<ButtonType> dialog=new Dialog<>(); EditorDialogs.style(dialog,getScene().getWindow()); dialog.setTitle(house?"Place a house":"Place a Whimkin");
        // Include out-of-bounds values deliberately: the service remains the authority.
        Spinner<Integer> x=new Spinner<>(0,50,0), y=new Spinner<>(0,50,0); x.setAccessibleText("Tile x"); y.setAccessibleText("Tile y");
        dialog.getDialogPane().setContent(new VBox(12,new Label("Zero-based tile coordinates"),new HBox(12,new VBox(4,new Label("X"),x),new VBox(4,new Label("Y"),y))));
        ButtonType place=new ButtonType("Place",ButtonBar.ButtonData.OK_DONE); dialog.getDialogPane().getButtonTypes().addAll(ButtonType.CANCEL,place);
        dialog.showAndWait().filter(place::equals).ifPresent(r->placeAt(house?"new-house":"new-creature",new Position(x.getValue(),y.getValue())));
    }
    /**
     * Rebuilds the roster from the active filters, selection, and home assignments.
     */
    private void renderList() {
        list.getChildren().clear(); if(vm.state()==null)return;
        for(Creature c:vm.state().creatures()) {
            if(!vm.matches.get().contains(c.id()))continue;
            House home=vm.home(c.id());
            CreatureNode portrait = new CreatureNode(c.appearance(), c.spiritType(), 36);
            // Group measures the transformed artwork, rather than its original 64px drawing space.
            StackPane avatar = new StackPane(new Group(portrait));
            avatar.getStyleClass().add("creature-avatar");
            avatar.setMinSize(44, 44);
            avatar.setPrefSize(44, 44);
            avatar.setMaxSize(44, 44);

            Label name = new Label(c.name());
            name.getStyleClass().add("creature-name");
            name.setMinWidth(0); name.setMaxWidth(Double.MAX_VALUE);
            Label spirit = new Label(Theme.emblem(c.spiritType()) + " " + Theme.typeName(c.spiritType()));
            spirit.getStyleClass().add("creature-spirit");
            spirit.setStyle("-fx-background-color: " + Theme.tint(c.spiritType()) + ";");
            Label homeLabel = Theme.label(home == null ? "No home yet" : home.name(), "creature-home");
            homeLabel.setWrapText(false); homeLabel.setMinWidth(0); homeLabel.setMaxWidth(Double.MAX_VALUE);
            VBox labels = new VBox(3, name, spirit, homeLabel);
            labels.setMinWidth(0);
            HBox.setHgrow(labels, Priority.ALWAYS);
            HBox content = new HBox(12, avatar, labels);
            content.setMinWidth(0); content.setAlignment(Pos.CENTER_LEFT);
            Button row = new Button();
            row.setMinWidth(0); row.setMaxWidth(Double.MAX_VALUE);
            row.setGraphic(content);
            row.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
            content.prefWidthProperty().bind(row.widthProperty().subtract(24));
            row.setTooltip(new Tooltip(c.name() + " · " + Theme.typeName(c.spiritType())
                    + "\n" + (home == null ? "No home yet" : home.name())));
            row.getStyleClass().add("creature-row");
            if(c.id().equals(vm.selection.get()))row.getStyleClass().add("selected-row");
            row.setAccessibleText(c.name()+", "+Theme.typeName(c.spiritType())+", "+(home==null?"no home":home.name()));
            row.setOnAction(e->vm.selection.set(c.id())); DragSupport.source(row,vm,()->"creature:"+c.id().toHexString()); list.getChildren().add(row);
        }
        if(list.getChildren().isEmpty())list.getChildren().add(Theme.label(vm.state().creatures().isEmpty()?"Your first friend is one drag away.":"No Whimkins match these filters.","muted"));
    }
}
