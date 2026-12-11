package whimkin.ui;

import javafx.collections.ListChangeListener;
import javafx.scene.control.*;
import javafx.scene.layout.*;

/**
 * Displays live Redis and MongoDB state, operation logs, and recovery demo controls.
 */
final class UnderTheHoodPanel extends VBox {
    private final EditorController controller;
    private final EditorViewModel vm;
    private final Label status=Theme.label("","muted"),mongo=Theme.label("","muted"),grid=Theme.label("","muted"),undo=Theme.label("","muted"),cache=Theme.label("","muted");
    private final Label keys=Theme.label("","mono");
    private final TextArea log=new TextArea();
    /**
     * Builds the diagnostics controls and subscribes to inspection updates.
     *
     * @param controller controller for the current editor
     */
    UnderTheHoodPanel(EditorController controller) {
        super(6);this.controller=controller;vm=controller.vm;getStyleClass().add("under-hood");
        setMinHeight(Region.USE_PREF_SIZE);
        for(Label label:new Label[]{status,mongo,grid,undo,cache,keys})label.setMinHeight(Region.USE_PREF_SIZE);
        log.setEditable(false);log.setWrapText(true);log.setPrefRowCount(2);log.setPrefHeight(78);log.setMinHeight(62);log.getStyleClass().add("operation-log");log.setAccessibleText("Last twenty operations and their expected steps");
        Button loss=Theme.button("Simulate Redis loss",()->{
            if(EditorDialogs.confirm(getScene().getWindow(),"Simulate Redis loss?","Delete only grid:"+vm.groveId().toHexString()+". MongoDB stays saved. Use Rebuild Redis Grid to resume editing.","Simulate loss"))controller.simulateLoss();});
        loss.disableProperty().bind(javafx.beans.binding.Bindings.createBooleanBinding(()->!vm.writable(),vm.busy,vm.snapshot));
        Button recover=Theme.button("Rebuild Redis Grid",()->controller.recover(vm.groveId()));recover.disableProperty().bind(vm.busy);
        Button explain=Theme.button("Explain indexes",controller::explain);explain.disableProperty().bind(vm.busy);
        Button raw=Theme.button("Raw values",this::raw);raw.disableProperty().bind(vm.busy);
        getChildren().addAll(Theme.label("Under the Hood","panel-title"),status,mongo,grid,undo,cache,keys,
                log,new FlowPane(6,6,loss,recover,explain,raw));
        vm.snapshot.addListener((o,a,b)->render());vm.inspection.addListener((o,a,b)->render());vm.lastWrite.addListener((o,a,b)->render());
        vm.log.addListener((ListChangeListener<String>)c->{log.setText(String.join("\n\n",vm.log));log.positionCaret(0);});
        render();
    }
    /**
     * Displays the current Redis keys, cache lifetime, and grid comparison.
     */
    private void render() {
        if(vm.state()==null)return;var snapshot=vm.snapshot.get();var inspection=vm.inspection.get();
        status.setText((snapshot.recovering()?"! RECOVERING":"✓ READY")+" · "+(inspection==null?"inspection unavailable":inspection.cacheDirty()?"cache bypassed":"cache clean"));
        mongo.setText("MongoDB · "+vm.state().creatures().size()+" Whimkins / "+vm.state().houses().size()+" houses\nLast write · "+vm.lastWrite.get());
        String id=vm.groveId().toHexString();keys.setText("grid:"+id+"\nundo:"+id+"\nvillage:"+id+":state");
        if(inspection==null){grid.setText("Redis grid · unavailable");undo.setText("Redis undo · unavailable");cache.setText("Redis cache · unavailable");return;}
        var redis=inspection.redis();boolean matches=redis.gridHash().equals(EditorViewModel.expectedGrid(vm.state()));
        grid.setText("Redis grid · "+redis.gridHash().size()+" fields · "+(matches?"✓ matches MongoDB":"! differs from MongoDB"));
        if(redis.undoJson().isEmpty())undo.setText("Redis undo · empty");
        else if(snapshot.undo().isPresent()){
            var entry=snapshot.undo().get();var house=vm.house(entry.houseId());undo.setText("Redis undo · "+(house==null?"removed house":house.name())+" @ "+EditorViewModel.tile(entry.position()));
        }else undo.setText("Redis undo · present / unavailable to decode");
        cache.setText("Redis cache · "+EditorViewModel.cacheText(redis));
    }
    /**
     * Opens a read-only view of the captured Redis values.
     */
    private void raw() {
        var inspection=vm.inspection.get();if(inspection==null){controller.message.accept("Redis inspection is unavailable.");return;}
        var redis=inspection.redis();
        EditorDialogs.text(getScene().getWindow(),"Actual Redis values", "grid:"+vm.groveId()+"\n"+new org.bson.Document(redis.gridHash()).toJson()+
                "\n\nundo:"+vm.groveId()+"\n"+redis.undoJson().orElse("(missing)")+"\n\nvillage:"+vm.groveId()+":state\n"+redis.cachedStateJson().orElse("(missing)")+
                "\n\nTTL: "+redis.cacheTtlSeconds()+"\nRecovering: "+inspection.recovering()+"\nCache dirty: "+inspection.cacheDirty());
    }
}
