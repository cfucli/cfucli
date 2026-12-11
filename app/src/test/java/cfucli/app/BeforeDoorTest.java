package cfucli.app;

import module java.base;
import cfucli.node.*;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** Review L3: the consent gate and the approver are set before the node's endpoint opens. */
class BeforeDoorTest {

    static String home;

    @BeforeAll
    static void scratch() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("door-test").toString());
    }

    @AfterAll
    static void restore() {
        System.setProperty("user.home", home);
    }

    @Test
    void theGateIsSetBeforeTheDoorOpens() {
        var doorOpenWhenSet = new AtomicBoolean(true);
        try (var host = NodeHost.open("early", NodeInfo.APP, s -> {
            doorOpenWhenSet.set(NodeInfo.read("early").isPresent());
            s.consent(ConsentGate.DENY);
        })) {
            assertFalse(doorOpenWhenSet.get(), "no port file yet when the gate was set");
            assertTrue(NodeInfo.read("early").isPresent(), "the door opened after");
        }
    }
}
