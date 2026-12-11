package cfucli.app;

import module java.base;
import cfucli.node.DelegatedUnlock;
import cfucli.node.NodeInfo;
import cfucli.relay.Contacts;
import cfucli.relay.SelfJvm;

/** Starting another window as its own process, which is what the manager's "share" and "connect"
 *  entries do.
 *  <p>
 *  A separate process rather than another Stage, because a node holds its store exclusively and
 *  each window is a node. It also means the tray can be killed without taking any window with it.
 *  <p>
 *  Since 0.4 the window ships inside cfucli.exe, so when jr started this process the new window is
 *  that same exe with the window verb - its own name, icon and AOT cache - rather than a bare javaw. */
public final class Relaunch {

    public static Path jar() {
        try {
            var src = Relaunch.class.getProtectionDomain().getCodeSource();
            if (src == null) throw new IllegalStateException("cannot locate the cfucli app jar");
            return Paths.get(src.getLocation().toURI());
        } catch (URISyntaxException e) {
            throw new IllegalStateException("cannot locate the cfucli app jar", e);
        }
    }

    /** The argument that tells a new window which contact to knock on: one token, the name after "=", so a name the
     *  other side chose can never become an option of its own (re-audit 2, R2-4). A name that is not plain (an older
     *  cfucli kept any) is refused: rename the contact first. */
    public static String connect(String contact) {
        if (!Contacts.plainName(contact))
            throw new IllegalArgumentException("the contact name " + contact.strip() + " has a quote, a backslash or a leading dash: rename it first");
        return "--connect=" + contact;
    }

    /** {@code cfucli.exe window <args>} with the exe's own flags, or javaw with the same flags (SelfJvm): a window
     *  started from a tray menu must not drag a console along.
     *  <p>
     *  {@code from}: the node this window is let in to (null for none). The new window is told to ask that node, and
     *  only that one, for the open vault, and right after it starts the node is told the new process is this window's
     *  own, so it is handed the vault once instead of asking the passphrase (DelegatedUnlock, re-audit 1 N1). */
    public static Process spawn(NodeInfo from, String... args) {
        var rest = new ArrayList<String>(List.of(args));
        if (from != null) rest.add(DelegatedUnlock.arg(from));
        var exe = SelfJvm.exe();
        var command = exe.isPresent()
                ? SelfJvm.viaExe(exe.get(), Stream.concat(Stream.of("window"), rest.stream()).toList())
                : SelfJvm.viaJava(null, true, List.of(), jar(), Main.class.getName(), rest);
        try {
            var p = cfucli.relay.SelfJvm.scrub(new ProcessBuilder(command)).inheritIO().start();
            if (from != null) DelegatedUnlock.started(from, p.pid());
            return p;
        } catch (IOException e) {
            throw new UncheckedIOException("cannot start another cfucli window", e);
        }
    }

    /** The jr exe this process runs in, when it is one that carries the cli as well as the window
     *  (the cli's window verb is what it is started with). */
    static Path selfExe() {
        var self = System.getProperty("io.github.jarrunner.jr.exe");
        if (self == null || self.isBlank()) return null;
        try {
            Class.forName("cfucli.cli.CfuCli", false, Relaunch.class.getClassLoader());
        } catch (ClassNotFoundException | LinkageError e) {
            return null;
        }
        var p = Paths.get(self);
        return Files.isRegularFile(p) ? p : null;
    }

    private Relaunch() {}
}
