package cfucli.app;

import module java.base;
import luvjfx.FxButton;

import static luvjfx.Fx.*;

/** What the session windows do that has no key in the one map (FKey): copy the session id, the font smaller and
 *  larger, clear this view. Buttons, so the mouse reaches them, and Tab then Enter for the keyboard. */
final class SessionButtons {

    static FxButton[] of(Runnable copyId, DoubleConsumer font, Runnable clear) {
        return new FxButton[] {
                button("Copy id").onAction(e -> copyId.run()),
                button("A-").onAction(e -> font.accept(-TerminalView.FONT_STEP)),
                button("A+").onAction(e -> font.accept(TerminalView.FONT_STEP)),
                button("Clear view").onAction(e -> clear.run())};
    }

    private SessionButtons() {}
}
