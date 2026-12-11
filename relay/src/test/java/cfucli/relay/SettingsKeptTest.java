package cfucli.relay;

import module java.base;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** Every setting survives a write: the machine name, the profile choice, the tab count and the sign-in waiver were left
 *  out of the written layout, so they were never saved and any other change wiped them. */
class SettingsKeptTest {

    static String home;

    @BeforeAll
    static void scratch() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("settings-kept-test").toString());
    }

    @AfterAll
    static void restore() {
        System.setProperty("user.home", home);
    }

    @Test
    void whatTheWindowSetsIsKeptThroughOtherChanges() {
        SettingsStore.update(s -> s.machineLabel("build-box"));
        SettingsStore.update(s -> s.shareProfile(false));
        SettingsStore.update(s -> s.agenticTabs(7));
        SettingsStore.update(s -> s.signInWaived(true));
        SettingsStore.update(s -> s.trustMinutes(240));
        SettingsStore.update(s -> s.terminalFontSize(15.0));
        var s = SettingsStore.load();
        assertEquals("build-box", s.machineLabel());
        assertEquals(Boolean.FALSE, s.shareProfile());
        assertEquals(7, s.agenticTabs());
        assertEquals(Boolean.TRUE, s.signInWaived());
        assertEquals(240, s.trustMinutes());
        assertEquals(15.0, s.terminalFontSize());
    }

    @Test
    void everyFieldIsWritten() {
        var written = new HashSet<String>();
        SettingsStore.others().forEach(f -> written.add(f.name()));
        SettingsStore.CREDENTIALS.keySet().forEach(f -> written.add(f.name()));
        for (var f : Settings.FIELDS) assertTrue(written.contains(f.name()), f.name() + " is never written to settings.toml");
    }
}
