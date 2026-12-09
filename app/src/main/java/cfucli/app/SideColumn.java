package cfucli.app;

import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Stage;
import littlejlib.vertbar.VertBar;

/** The left column around the rail: the rail is rebuilt on every refresh, so what must stay put lives here. */
final class SideColumn {

    static VBox of(VBox rail, Runnable exit) {
        var empty = VertBar.dragArea(new Region());
        VBox.setVgrow(empty, Priority.ALWAYS);
        var key = new Label("F11");
        key.getStyleClass().add("kbd");
        var quit = new Button("Exit cfucli", key);
        quit.setContentDisplay(ContentDisplay.RIGHT);
        quit.setGraphicTextGap(10);
        quit.getStyleClass().add("exit");
        // never focused: it was first in line, and a stray Enter would have quit
        quit.setFocusTraversable(false);
        quit.setMaxWidth(Double.MAX_VALUE);
        quit.setMinHeight(Region.USE_PREF_SIZE);
        quit.setOnAction(e -> exit.run());
        var side = new VBox(rail, empty, quit);
        side.getStyleClass().add("rail");
        side.setMinHeight(0);
        return side;
    }

    /** Laid over the gate's shade, so a locked window can still be moved, minimised and closed. */
    static VertBar titleBar(Stage stage) {
        var bar = new VertBar(stage).icon(Icons.render(64, Icons.TRAY_ACCENT)).title("cfucli");
        bar.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        bar.setPrefWidth(235);
        StackPane.setAlignment(bar, Pos.TOP_LEFT);
        return bar;
    }

    private SideColumn() {}
}
