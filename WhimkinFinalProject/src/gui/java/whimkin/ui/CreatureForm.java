package whimkin.ui;

import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import whimkin.model.*;

/** Shared creator / inspector fields, including a live vector preview. */
final class CreatureForm extends VBox {
    final TextField name = new TextField("Sprout");
    final ComboBox<SpiritType> type = new ComboBox<>();
    final ComboBox<ShapeKind> shape = new ComboBox<>();
    final ColorPicker color = new ColorPicker(Color.web("#A5D8F6"));
    final StackPane preview = new StackPane();
    CreatureForm() {
        super(8); name.setPromptText("Name your Whimkin"); name.setAccessibleText("Whimkin name");
        Label count=Theme.label("6 / 40","muted"); name.textProperty().addListener((o,a,b)->count.setText(b.length()+" / 40"));
        type.getItems().setAll(SpiritType.values()); type.setValue(SpiritType.FIRE); type.setMaxWidth(Double.MAX_VALUE); type.setAccessibleText("Spirit type");
        type.setConverter(new javafx.util.StringConverter<>() {
            public String toString(SpiritType t) { return t==null?"":Theme.emblem(t)+" "+Theme.typeName(t); }
            public SpiritType fromString(String s) { return SpiritType.valueOf(s); }
        });
        shape.getItems().setAll(ShapeKind.values()); shape.setValue(ShapeKind.CIRCLE); shape.setAccessibleText("Body shape"); shape.setMaxWidth(Double.MAX_VALUE);
        color.setAccessibleText("Custom body color"); color.setMaxWidth(Double.MAX_VALUE);
        FlowPane spirits=new FlowPane(4,4),shapes=new FlowPane(4,4);
        ToggleGroup spiritGroup=new ToggleGroup(),shapeGroup=new ToggleGroup();
        for(SpiritType spirit:SpiritType.values()) {
            ToggleButton chip=new ToggleButton(Theme.emblem(spirit)+" "+Theme.typeName(spirit));chip.getStyleClass().add("choice-chip");
            chip.setStyle("-fx-background-color: "+Theme.tint(spirit)+";");chip.setToggleGroup(spiritGroup);chip.setSelected(spirit==type.getValue());
            chip.setOnAction(e->{type.setValue(spirit);chip.setSelected(true);});
            type.valueProperty().addListener((o,a,b)->chip.setSelected(b==spirit));spirits.getChildren().add(chip);
        }
        for(ShapeKind kind:ShapeKind.values()) {
            String title=switch(kind){case CIRCLE->"Circle";case ELLIPSE->"Oval";case RECTANGLE->"Box";case POLYGON->"Hex";};
            ToggleButton chip=new ToggleButton(title);chip.getStyleClass().add("choice-chip");chip.setToggleGroup(shapeGroup);chip.setSelected(kind==shape.getValue());chip.setAccessibleText("Body shape "+kind);
            chip.setOnAction(e->{shape.setValue(kind);chip.setSelected(true);});shape.valueProperty().addListener((o,a,b)->chip.setSelected(b==kind));shapes.getChildren().add(chip);
        }
        FlowPane swatches = new FlowPane(4,4);
        for(String hex:new String[]{"#FFB9A3","#A5D8F6","#B9DDA3","#D9CCF6","#F6A5A5","#FFD98A","#8ED6AE","#E6CD92"}) {
            Button swatch=Theme.button("",()->color.setValue(Color.web(hex)),"swatch");
            swatch.setStyle("-fx-background-color: "+hex+";"); swatch.setAccessibleText("Body color "+hex); swatch.setTooltip(new Tooltip(hex)); swatches.getChildren().add(swatch);
        }
        preview.setMinHeight(78); preview.setPrefHeight(78); preview.getStyleClass().add("preview"); preview.setAlignment(Pos.CENTER);
        getChildren().addAll(name,count,Theme.label("Spirit","field-label"),spirits,Theme.label("Body shape","field-label"),shapes,
                Theme.label("Body color · independent of spirit","field-label"),swatches,color,preview);
        name.textProperty().addListener((o,a,b)->draw()); type.valueProperty().addListener((o,a,b)->draw());
        shape.valueProperty().addListener((o,a,b)->draw()); color.valueProperty().addListener((o,a,b)->draw()); draw();
    }
    Appearance appearance() {
        Color c=color.getValue(); return new Appearance(String.format("#%02X%02X%02X",Math.round(c.getRed()*255),Math.round(c.getGreen()*255),Math.round(c.getBlue()*255)),shape.getValue());
    }
    void set(Creature c) { name.setText(c.name()); type.setValue(c.spiritType()); shape.setValue(c.appearance().shape()); color.setValue(Color.web(c.appearance().color())); }
    private void draw() {
        preview.getChildren().setAll(new CreatureNode(appearance(),type.getValue(),64));
        preview.setAccessibleText(name.getText()+", "+Theme.typeName(type.getValue())+", "+shape.getValue()+". Drag onto a tile or use Place on tile.");
    }
}
