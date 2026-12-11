package whimkin.ui;

import javafx.geometry.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import whimkin.model.*;

final class CreatorPanel extends VBox {
    final CreatureForm form=new CreatureForm();
    final TextField houseName=new TextField("Cottage 1");
    private final EditorController controller;
    private final EditorViewModel vm;
    private final VBox list=new VBox(6);
    CreatorPanel(EditorController controller) {
        super(12); this.controller=controller; vm=controller.vm; getStyleClass().add("rail-content");
        list.setAlignment(Pos.TOP_CENTER);
        list.setFillWidth(false);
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
        getChildren().addAll(maker,new Separator(),house,new Separator(),Theme.label("Whimkins","panel-title"),list);
        vm.snapshot.addListener((o,a,b)->{renderList();if(b!=null&&houseName.getText().matches("Cottage \\d+")){
            int n=1;while(hasHouseName("Cottage "+n))n++;houseName.setText("Cottage "+n);
        }}); vm.matches.addListener((o,a,b)->renderList());
        vm.selection.addListener((o,a,b)->renderList()); renderList();
    }
    private boolean hasHouseName(String name){return vm.state().houses().stream().anyMatch(h->h.name().equals(name));}
    void placeAt(String payload,Position position) {
        if(payload.equals("new-creature")) controller.placeCreature(form.name.getText(),form.type.getValue(),form.appearance(),position);
        else if(payload.equals("new-house")) { controller.placeHouse(houseName.getText(),position); }
    }
    private void placeDialog(boolean house) {
        Dialog<ButtonType> dialog=new Dialog<>(); EditorDialogs.style(dialog,getScene().getWindow()); dialog.setTitle(house?"Place a house":"Place a Whimkin");
        // Include out-of-bounds values deliberately: the service remains the authority.
        Spinner<Integer> x=new Spinner<>(0,50,0), y=new Spinner<>(0,50,0); x.setAccessibleText("Tile x"); y.setAccessibleText("Tile y");
        dialog.getDialogPane().setContent(new VBox(12,new Label("Zero-based tile coordinates"),new HBox(12,new VBox(4,new Label("X"),x),new VBox(4,new Label("Y"),y))));
        ButtonType place=new ButtonType("Place",ButtonBar.ButtonData.OK_DONE); dialog.getDialogPane().getButtonTypes().addAll(ButtonType.CANCEL,place);
        dialog.showAndWait().filter(place::equals).ifPresent(r->placeAt(house?"new-house":"new-creature",new Position(x.getValue(),y.getValue())));
    }
    private void renderList() {
        list.getChildren().clear(); if(vm.state()==null)return;
        for(Creature c:vm.state().creatures()) {
            if(!vm.matches.get().contains(c.id()))continue;
            House home=vm.home(c.id());
            CreatureNode portrait = new CreatureNode(c.appearance(), c.spiritType(), 28);
            portrait.setTranslateX(0);
            portrait.setTranslateY(0);
            StackPane avatar = new StackPane(portrait);
            avatar.setMinSize(32, 32);
            avatar.setPrefSize(32, 32);

            Label detail = Theme.label(Theme.emblem(c.spiritType()) + " " + Theme.typeName(c.spiritType())
                    + " · " + (home == null ? "no home" : home.name()), "muted");
            VBox labels = new VBox(1, new Label(c.name()), detail);
            labels.setMinWidth(0);
            HBox content = new HBox(8, avatar, labels);
            content.setAlignment(Pos.CENTER);
            Button row = new Button();
            row.setGraphic(content);
            row.getStyleClass().add("creature-row");
            if(c.id().equals(vm.selection.get()))row.getStyleClass().add("selected-row");
            row.setAccessibleText(c.name()+", "+Theme.typeName(c.spiritType())+", "+(home==null?"no home":home.name()));
            row.setOnAction(e->vm.selection.set(c.id())); DragSupport.source(row,vm,()->"creature:"+c.id().toHexString()); list.getChildren().add(row);
        }
        if(list.getChildren().isEmpty())list.getChildren().add(Theme.label(vm.state().creatures().isEmpty()?"Your first friend is one drag away.":"No Whimkins match these filters.","muted"));
    }
}
