package cfucli.app;

import module java.base;
import javafx.animation.PauseTransition;
import cfucli.node.RemoteState;

/** The host owns the geometry (ViewerTty.resize does nothing), so a tab narrower than the host's columns wrapped every
 *  long line of the mirror and garbled it (PRP 19: a 120-column host in a narrow tab). The terminal in the tab shrinks
 *  its font instead until the host's columns and rows fit, and grows back to the person's own size when there is room
 *  again. Nothing is saved: the size the person chose stays theirs. */
final class HostFit {

    final TerminalView view;
    final Supplier<RemoteState> remote;
    final double base;
    final PauseTransition later = new PauseTransition(javafx.util.Duration.millis(120));

    HostFit(TerminalView view, Supplier<RemoteState> remote, double base) {
        this.view = view;
        this.remote = remote;
        this.base = base;
        later.setOnFinished(e -> fit());
        view.pane().widthProperty().addListener((o, was, is) -> soon());
        view.pane().heightProperty().addListener((o, was, is) -> soon());
    }

    /** After the layout settles: a resize fires many times while the window is dragged. */
    void soon() {
        later.playFromStart();
    }

    void fit() {
        var r = remote.get();
        if (r == null || !r.known() || view.pane().getWidth() <= 0) return;
        var size = fitted(base, view.fontSize(), view.columns(), view.rows(), r.columns(), r.rows());
        if (size != view.fontSize()) view.fontSize(size);
    }

    /** The font that shows at least the host's columns and rows, given what {@code current} shows now; never above the
     *  person's own size, never below the smallest readable one, in half points so it does not wobble. */
    static double fitted(double base, double current, int columns, int rows, int hostColumns, int hostRows) {
        if (columns <= 0 || rows <= 0 || hostColumns <= 0 || hostRows <= 0) return current;
        var room = Math.min((double) columns / hostColumns, (double) rows / hostRows);
        var wanted = Math.max(TerminalTheme.MIN_SIZE, Math.min(base, Math.floor(current * room * 0.98 * 2) / 2));
        // a fit only ever moves one way for the room it has, so it never wobbles between two sizes
        var fits = columns >= hostColumns && rows >= hostRows;
        return fits ? Math.max(current, Math.min(base, wanted)) : Math.min(current, wanted);
    }

    /** How much larger the cells are at the person's size than now, for sizing the window to the host (F6). */
    double scaleToBase() {
        return base / view.fontSize();
    }
}
