package cfucli.app;

import module java.base;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The one function-key map: one meaning per key, F11 the terminals' keys-to-the-shell, nothing for Exit. */
class FKeyTest {

    @Test
    void eachKeyHasOneMeaning() {
        var codes = Arrays.stream(FKey.values()).map(k -> k.code).toList();
        assertEquals(codes.size(), new HashSet<>(codes).size(), "a key twice in the map: " + codes);
        assertTrue(codes.stream().allMatch(KeyCode::isFunctionKey), "only plain function keys, no combinations");
    }

    @Test
    void f11IsKeysToTheShellAndExitHasNoKey() {
        assertEquals(FKey.SHELL_KEYS, FKey.of(KeyCode.F11).orElseThrow());
        assertTrue(Arrays.stream(FKey.values()).noneMatch(k -> k.does.toLowerCase().contains("exit")));
        assertEquals("F8  End session", FKey.END.on("End session"));
        assertArrayEquals(new String[] {"F1", "details", "F11", "keys to the shell"}, FKey.legend(FKey.DETAILS, FKey.SHELL_KEYS));
    }
}
