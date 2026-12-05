package cfucli.design;

import atlantafx.base.theme.PrimerDark;
import atlantafx.base.theme.PrimerLight;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.List;

/**
 * Loads every screen of the window design and writes a PNG of each, so the design can be looked at without SceneBuilder.
 * The screens carry dummy data only. A screen's FXML may set these properties on any node, and they apply to that node's subtree:
 * outer (selected outer tab), inner (selected tab inside a connection), set (selected settings page), keys ("F2=approve;Esc=refuse"),
 * theme ("light") and signed ("false"). A real controller will do the same from live data.
 * Usage: Render [outputDir]   (default: png next to the project)
 */
public class Render extends Application {

    static final List<String> SCREENS = List.of(
            "01-home", "01b-home-light", "02-settings-account", "03-settings-relays", "04-settings-window",
            "05-conn-activity", "06-conn-terminal", "07-conn-screen", "08-conn-exchange", "09-conn-chat", "10-conn-call",
            "11-approvals", "12-popup-not-signed-in", "13-popup-ask", "13b-popup-terminal-only", "14-tray");

    static String outDir = "png";

    public static void main(String[] args) {
        if (args.length > 0) outDir = args[0];
        launch(Render.class, args);
    }

    @Override
    public void start(Stage stage) {
        new File(outDir).mkdirs();
        for (String name : SCREENS) {
            var url = Render.class.getResource(name + ".fxml");
            if (url == null) { System.out.println("missing  " + name); continue; }
            try {
                Parent root = FXMLLoader.load(url);
                boolean light = apply(root);
                Application.setUserAgentStylesheet(light ? new PrimerLight().getUserAgentStylesheet() : new PrimerDark().getUserAgentStylesheet());
                var scene = new Scene(root);
                stage.setScene(scene);
                root.applyCss();
                root.layout();
                WritableImage img = root.snapshot(null, null);
                write(img, new File(outDir, name + ".png"));
                System.out.println("rendered " + name + "  " + (int) img.getWidth() + "x" + (int) img.getHeight());
            } catch (Exception e) {
                System.out.println("FAILED   " + name + ": " + e);
                for (Throwable c = e.getCause(); c != null; c = c.getCause()) System.out.println("   cause: " + c);
            }
        }
        Platform.exit();
    }

    /** Applies the design properties found anywhere in the tree; returns true when a light theme was asked for. */
    static boolean apply(Node node) {
        boolean light = false;
        var p = node.getProperties();
        if (p.get("outer") instanceof String s) select(node, "#tab-" + s);
        if (p.get("inner") instanceof String s) select(node, "#in-" + s);
        if (p.get("set") instanceof String s) select(node, "#set-" + s);
        if ("light".equals(p.get("theme"))) light = true;
        if ("false".equals(p.get("signed"))) {
            show(node.lookup("#meBlock"), false);
            show(node.lookup("#meOff"), true);
        }
        if (p.get("keys") instanceof String keys && node.lookup("#keys") instanceof HBox box) {
            box.getChildren().clear();
            for (String pair : keys.split(";")) {
                String[] kv = pair.split("=", 2);
                var k = new Label(kv[0]);
                k.getStyleClass().add("kbd");
                var one = new HBox(5, k, new Label(kv.length > 1 ? kv[1] : ""));
                one.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
                box.getChildren().add(one);
            }
        }
        if (node instanceof Parent parent)
            for (Node child : parent.getChildrenUnmodifiable()) light |= apply(child);
        return light;
    }

    static void select(Node scope, String selector) {
        Node n = scope.lookup(selector);
        if (n != null && !n.getStyleClass().contains("sel")) n.getStyleClass().add("sel");
        else if (n == null) System.out.println("   no node " + selector);
    }

    static void show(Node n, boolean on) {
        if (n == null) return;
        n.setVisible(on);
        n.setManaged(on);
    }

    static void write(WritableImage img, File file) throws Exception {
        int w = (int) img.getWidth(), h = (int) img.getHeight();
        var out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        PixelReader r = img.getPixelReader();
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) out.setRGB(x, y, r.getArgb(x, y));
        ImageIO.write(out, "png", file);
    }
}
