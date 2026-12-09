package cfucli.video;

import module java.base;

/** Says to every cfucli window of this user on this machine that the screen is being recorded, whichever node or home
 *  records it: one small file per recording in the temp folder, named by the recording process, gone when it ends.
 *  A window shows the red indicator and keeps the account out of sight while any is there. */
public final class RecordingMarker {

    static final AtomicLong COUNT = new AtomicLong();

    public static Path dir() {
        return Path.of(System.getProperty("java.io.tmpdir"), "cfucli-recording");
    }

    static Path write(String file) {
        try {
            var dir = Files.createDirectories(dir());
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
        if (!Files.isDirectory(dir)) return List.of();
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
