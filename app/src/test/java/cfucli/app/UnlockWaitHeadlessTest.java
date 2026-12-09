package cfucli.app;

import module java.base;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.PasswordField;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** A connect window must not knock while the vault is still locked: the work waits for the unlock dialog. */
class UnlockWaitHeadlessTest {

    static String home;

    @BeforeAll
    static void start() throws Exception {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("unlock-test").toString());
        System.setProperty("glass.platform", "Headless");
        System.setProperty("prism.order", "sw");
        var up = new CountDownLatch(1);
        try {
            Platform.startup(up::countDown);
        } catch (IllegalStateException alreadyRunning) {
            up.countDown();
        }
        Platform.setImplicitExit(false);
        KeysByHand.device();
        assertTrue(up.await(30, TimeUnit.SECONDS));
    }

    @AfterAll
    static void restore() {
        System.setProperty("user.home", home);
    }

    static <T> T onFx(Supplier<T> work) throws Exception {
        var done = new CompletableFuture<T>();
        Platform.runLater(() -> {
            try {
                done.complete(work.get());
            } catch (Throwable t) {
                done.completeExceptionally(t);
            }
        });
        return done.get(60, TimeUnit.SECONDS);
    }

    static void fields(Node n, List<PasswordField> out) {
        if (n instanceof PasswordField p) out.add(p);
        if (n instanceof Parent p) p.getChildrenUnmodifiable().forEach(c -> fields(c, out));
    }

    @Test
    void theWorkRunsOnlyAfterTheUnlock() throws Exception {
        try (var host = NodeHost.open("unlocktest")) {
            var ran = new AtomicInteger();
            onFx(() -> {
                UnlockDialog.showIfLocked(null, host.service(), ran::incrementAndGet);
                return null;
            });
            assertEquals(0, ran.get(), "nothing starts while the dialog is open");
            onFx(() -> {
                var dialog = (Stage) Window.getWindows().stream()
                        .filter(w -> w instanceof Stage s && s.getTitle().contains("passphrase")).findFirst().orElseThrow();
                var found = new ArrayList<PasswordField>();
                fields(dialog.getScene().getRoot(), found);
                found.forEach(p -> p.setText("correct horse battery"));
                found.get(1).fireEvent(new ActionEvent());
                return null;
            });
            assertEquals(1, onFx(ran::get), "and then it does");
        }
    }
}
