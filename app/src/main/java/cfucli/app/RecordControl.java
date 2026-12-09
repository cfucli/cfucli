package cfucli.app;

import module java.base;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.*;
import com.fasterxml.jackson.databind.JsonNode;
import cfucli.node.NodeClient;
import cfucli.video.RecordingMarker;

/** Screen recording in the window (PRP 001A): the record control of a connection (F7, or the mouse), and the red
 *  indicator in the status bar whenever any node of this machine records its screen. The work is the node's record
 *  verb, the same one `cfucli record` uses. */
final class RecordControl {

    /** Longer than the far side's own wait for its person to answer (VideoFar.ANSWER). */
    static final Duration CALL = Duration.ofSeconds(120);

    /** F7 records this screen or stops; on a viewer, a second button records both screens. */
    static Node buttons(NodeCard c, Consumer<String> say, Runnable refresh) {
        var box = new HBox(8);
        box.setAlignment(Pos.CENTER_LEFT);
        if (c == null || c.role() == null || !(c.role().equals("host") || c.role().equals("viewer"))) return box;
        var on = Boolean.TRUE.equals(c.recording());
        var mine = MainWindow.button(FKey.RECORD.on(on ? "Stop recording" : "Record this screen"), false, () -> toggle(c, say, refresh));
        if (on) mine.getStyleClass().add("rec");
        box.getChildren().add(mine);
        if (c.role().equals("viewer") && !on) box.getChildren().add(MainWindow.button("Record both screens", false, () -> call(c.node(), "start", "both", say, refresh)));
        if (c.farRecording() != null) {
            var far = new Label("● they are recording their screen");
            far.getStyleClass().add("rec");
            box.getChildren().add(far);
        }
        return box;
    }

    static void toggle(NodeCard c, Consumer<String> say, Runnable refresh) {
        if (c == null) return;
        var both = "viewer".equals(c.role()) && c.farRecording() != null;
        call(c.node(), Boolean.TRUE.equals(c.recording()) ? "stop" : "start", Boolean.TRUE.equals(c.recording()) && both ? "both" : "here", say, refresh);
    }

    static void call(String node, String action, String side, Consumer<String> say, Runnable refresh) {
        say.accept(action.equals("start") ? "starting the recording..." : "finishing the video file...");
        Thread.ofPlatform().daemon().name("record " + action).start(() -> {
            String msg;
            try {
                msg = told(action, new NodeClient(node).asWindow().call("record", Map.<String, Object>of("action", action, "side", side), CALL));
            } catch (RuntimeException e) {
                msg = "recording: " + Dialogs.reason(e);
            }
            var m = msg;
            Platform.runLater(() -> {
                say.accept(m);
                refresh.run();
            });
        });
    }

    static String told(String action, JsonNode r) {
        var parts = new ArrayList<String>();
        for (var side : List.of("here", "far")) {
            var n = r.path(side);
            if (n.isMissingNode()) continue;
            var who = side.equals("here") ? "this screen" : "their screen";
            if (n.hasNonNull("error")) parts.add(who + ": " + n.path("error").asText());
            else if (action.equals("start")) parts.add("recording " + who + " to " + n.path("file").asText());
            else parts.add(who + " saved" + (n.hasNonNull("file") ? " to " + n.path("file").asText() : n.hasNonNull("last") ? ": " + n.path("last").asText() : ""));
        }
        return String.join("; ", parts);
    }

    static Label indicator() {
        var l = new Label("");
        l.getStyleClass().add("rec");
        l.setMinWidth(Region.USE_PREF_SIZE);
        return l;
    }

    static volatile int shown;

    /** "● REC" whenever anything of cfucli records this screen: a node of this window's home, or any other (the markers). */
    static void show(Label l, List<NodeCard> nodes) {
        var count = count(nodes);
        shown = count;
        l.setText(count == 0 ? "" : "● REC  this screen is being recorded" + (count > 1 ? " (" + count + " recordings)" : ""));
    }

    static int count(List<NodeCard> nodes) {
        return Math.max(RecordingMarker.live().size(), (int) nodes.stream().filter(n -> Boolean.TRUE.equals(n.recording())).count());
    }

    /** True when the indicator would change, so the window redraws although no node's status did. */
    static boolean changed(List<NodeCard> nodes) {
        return count(nodes) != shown;
    }

    /** While the screen is recorded the window keeps the account (address, picture) out of the video. */
    static boolean hidingAccount() {
        return shown > 0;
    }

    private RecordControl() {}
}
