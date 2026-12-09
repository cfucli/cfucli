package cfucli.video;

import module java.base;

/** Where recordings go and what they are called: the user's Videos folder (Movies on a Mac), in a cfucli folder,
 *  named by the UTC time they started and the side that made them, so the two files of one session sort together. */
public final class VideoFiles {

    static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH-mm-ss'Z'").withZone(ZoneOffset.UTC);

    public static Path defaultFolder() {
        var home = Path.of(System.getProperty("user.home"));
        var mac = System.getProperty("os.name", "").toLowerCase().contains("mac");
        return home.resolve(mac ? "Movies" : "Videos").resolve("cfucli");
    }

    public static Path folder(String folder) {
        return folder == null || folder.isBlank() ? defaultFolder() : Path.of(folder).toAbsolutePath().normalize();
    }

    /** cfucli-2026-12-09T10-15-00Z-viewer.mp4; a second recording in the same second gets -2, -3. */
    public static Path name(Path folder, Instant at, String role, String extension) {
        var base = "cfucli-" + STAMP.format(at) + "-" + safe(role);
        var file = folder.resolve(base + extension);
        for (var i = 2; Files.exists(file); i++) file = folder.resolve(base + "-" + i + extension);
        return file;
    }

    static String safe(String role) {
        var s = role == null || role.isBlank() ? "here" : role.replaceAll("[^A-Za-z0-9._-]", "-");
        return s.length() > 40 ? s.substring(0, 40) : s;
    }

    private VideoFiles() {}
}
