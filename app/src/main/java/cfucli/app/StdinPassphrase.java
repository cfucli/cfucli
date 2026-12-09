package cfucli.app;

import module java.base;

/** {@code --passphrase-stdin}: the passphrase on stdin, one line, read before the window opens. The
 *  main window uses it once, in place of typing it on its unlock screen, so a script that restarts
 *  the window (an upgrade done remotely) leaves it unlocked and trusted with nobody at the keyboard.
 *  The window proves it itself, exactly as if it had been typed: the node trusts only a window
 *  that proved the passphrase (PRP 000W). Wrong or absent, the screen asks as before. */
final class StdinPassphrase {

    static final String FLAG = "--passphrase-stdin";
    static final AtomicReference<char[]> HELD = new AtomicReference<>();

    static String[] strip(String[] args) {
        var rest = new ArrayList<>(List.of(args));
        if (rest.remove(FLAG)) read(System.in);
        return rest.toArray(String[]::new);
    }

    static void read(InputStream in) {
        try {
            var line = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)).readLine();
            // Windows PowerShell 5.1 can put a byte-order mark before what it pipes: it is not part of the passphrase
            if (line != null && line.startsWith("﻿")) line = line.substring(1);
            if (line != null && !line.isEmpty()) HELD.set(line.toCharArray());
        } catch (IOException e) {
            System.err.println("[window] could not read the passphrase from stdin: " + e.getMessage());
        }
    }

    /** Once: the passphrase, if one was given and not yet used. */
    static Optional<char[]> take() {
        return Optional.ofNullable(HELD.getAndSet(null));
    }

    private StdinPassphrase() {}
}
