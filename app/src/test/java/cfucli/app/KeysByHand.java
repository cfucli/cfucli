package cfucli.app;

import module java.base;
import javafx.scene.Scene;
import javafx.scene.input.InputEvent;
import leasegate.frame.InputOrigin;
import leasegate.frame.PhysicalInput;

/** Headless tests fire keys and clicks into scenes; in a guarded scene (Physical) leasegate would take them for a
 *  program's. This says where they come from, as leasegate's own trials do (through reflection, tests only). */
final class KeysByHand {

    static void from(InputOrigin origin) {
        try {
            var f = PhysicalInput.class.getDeclaredField("source");
            f.setAccessible(true);
            f.set(null, (BiFunction<InputEvent, Scene, InputOrigin>) (e, s) -> origin);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static void device() {
        from(InputOrigin.DEVICE);
    }

    private KeysByHand() {}
}
