package cfucli.relay;

import module java.base;

/** Offline: loads ~/cfucli/settings.toml, prints what was read, saves it back and prints the file
 *  as written. The written file is a contract people edit by hand, so run this on a copy before
 *  and after any change to {@link SettingsStore} and diff the two outputs. Never on the real home:
 *  mvn exec:java -Dexec.mainClass=cfucli.relay.SettingsSaveProbe -Dexec.classpathScope=test -pl relay
 *  with CFUCLI_TEST_HOME set to a scratch folder holding cfucli/settings.toml. */
public final class SettingsSaveProbe {

    public static void main(String[] args) throws Exception {
        var home = System.getenv("CFUCLI_TEST_HOME");
        if (home == null || home.isBlank()) throw new IllegalStateException("set CFUCLI_TEST_HOME - this probe rewrites the settings file");
        System.setProperty("user.home", home);
        var s = SettingsStore.load();
        System.out.println("loaded: " + s);
        SettingsStore.save(s);
        System.out.println("---- written ----");
        System.out.print(Files.readString(SettingsStore.path()));
        System.out.println("---- reloaded equal: " + s.equals(SettingsStore.load()));
    }

    private SettingsSaveProbe() {}
}
