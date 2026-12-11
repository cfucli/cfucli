package cfucli.app;

import module java.base;

/** JavaFX refuses to launch when main lives on the Application subclass inside a shaded jar - the
 *  module system cannot see javafx.graphics from there and reports the toolkit as missing. A plain
 *  holder class that calls launch is the standard way round it. */
public final class Main {

    public static void main(String[] args) {
        var rest = StdinPassphrase.strip(args);
        // the main window is already open in another process: it shows itself, and this start has nothing to do
        // started by a cli (--background): another app already running is simply enough, nothing is shown to the person
        if (OneWindow.isMain(rest) && OneWindow.showOther(!List.of(rest).contains("--background"))) System.exit(0);
        cfucli.node.IdleTrimmer.start();
        CfuCliApp.main(rest);
    }

    private Main() {}
}
