package cfucli.video;

/** The main screen of this machine, read again and again. One instance belongs to one thread: the recorder's. */
public interface Screen extends AutoCloseable {

    /** The size every frame will have (even numbers). */
    int width();

    int height();

    /** Fills the shot with the screen as it is now, mouse pointer included where the system lets us draw it. */
    void grab(Shot into);

    String kind();

    @Override
    void close();

    /** The system's own capture where there is one, java.awt.Robot elsewhere. */
    static Screen open() {
        var os = System.getProperty("os.name", "").toLowerCase();
        try {
            if (os.contains("win")) return new WinScreen();
            if (os.contains("mac")) return new MacScreen();
        } catch (RuntimeException | LinkageError e) {
            System.err.println("[video] the system capture failed (" + e.getMessage() + "), trying java.awt.Robot");
        }
        return new RobotScreen();
    }
}
