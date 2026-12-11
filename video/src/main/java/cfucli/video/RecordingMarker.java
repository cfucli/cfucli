package cfucli.video;

import module java.base;

/** Says to every cfucli window of this user on this machine that the screen is being recorded, whichever node or home
 *  records it: one small file per recording in the temp folder, named by the recording process, gone when it ends.
 *  A window shows the red indicator and keeps the account out of sight while any is there. */
public final class RecordingMarker {

    static final AtomicLong COUNT = new AtomicLong();

    static final boolean POSIX = FileSystems.getDefault().supportedFileAttributeViews().contains("posix");

    public static Path dir() {
        var tmp = Path.of(System.getProperty("java.io.tmpdir"));
        if (!POSIX) return tmp.resolve("cfucli-recording");
        // On macOS and Linux the temp folder is shared: this user's own runtime folder when the system gives one,
        // else a folder named for the user (audit L6; it is checked before use, see trusted).
        var xdg = System.getenv("XDG_RUNTIME_DIR");
        return xdg != null && !xdg.isBlank() && Path.of(xdg).isAbsolute() ? Path.of(xdg, "cfucli-recording")
                : tmp.resolve("cfucli-recording-" + System.getProperty("user.name", "user"));
    }

    /** A folder in a shared place may have been made first by another user, or be a link: it is used only when it is
     *  a real folder of this user that nobody else can write to; otherwise no marker is written or read from it. */
    static boolean trusted(Path dir) {
        if (!POSIX) return true;
        try {
            if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) return false;
            return Files.getOwner(dir, LinkOption.NOFOLLOW_LINKS).getName().equals(System.getProperty("user.name"))
                    && Files.getPosixFilePermissions(dir, LinkOption.NOFOLLOW_LINKS).equals(PosixFilePermissions.fromString("rwx------"));
        } catch (IOException e) {
            return false;
        }
    }

    /** Makes the folder (700) when it is not there; false when what is there cannot be trusted. */
    static boolean prepared(Path dir) throws IOException {
        if (POSIX && !Files.exists(dir, LinkOption.NOFOLLOW_LINKS))
            Files.createDirectories(dir, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        else Files.createDirectories(dir);
        return trusted(dir);
    }

    static Path write(String file) {
        try {
            var dir = dir();
            if (!prepared(dir)) return null;
            var marker = dir.resolve(ProcessHandle.current().pid() + "-" + COUNT.incrementAndGet() + ".txt");
            Files.writeString(marker, file);
            return marker;
        } catch (IOException e) {
            return null;
        }
    }

    static void remove(Path marker) {
        try {
            if (marker != null) Files.deleteIfExists(marker);
        } catch (IOException ignored) {
        }
    }

    /** The files being recorded right now; markers left by a process that died are cleared on the way. */
    public static List<String> live() {
        var dir = dir();
        if (!Files.isDirectory(dir) || !trusted(dir)) return List.of();
        var out = new ArrayList<String>();
        try (var files = Files.list(dir)) {
            for (var f : files.toList()) {
                var name = f.getFileName().toString();
                var pid = name.contains("-") ? name.substring(0, name.indexOf('-')) : "";
                if (pid.chars().allMatch(Character::isDigit) && !pid.isEmpty() && ProcessHandle.of(Long.parseLong(pid)).isPresent()) {
                    try {
                        out.add(Files.readString(f).strip());
                    } catch (IOException ignored) {
                    }
                } else remove(f);
            }
        } catch (IOException ignored) {
        }
        return out;
    }

    private RecordingMarker() {}
}
