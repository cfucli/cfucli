package cfucli.relay;

import module java.base;

public final class Home {

    private static final Set<Path> PRIVATE = ConcurrentHashMap.newKeySet();
    private static final boolean POSIX = FileSystems.getDefault().supportedFileAttributeViews().contains("posix");

    public static Path dir() {
        return ensure(Paths.get(System.getProperty("user.home"), "cfucli"));
    }

    public static Path file(String name) {
        return dir().resolve(name);
    }

    public static Path subdir(String name) {
        return ensure(dir().resolve(name));
    }

    static Path ensure(Path p) {
        try {
            Files.createDirectories(p);
            privateToOwner(p);
            return p;
        } catch (Exception e) {
            throw new IllegalStateException("cannot create " + p, e);
        }
    }

    /** On macOS and Linux a home folder made with the default umask (755) lets other users of the machine read
     *  the recordings, settings and logs inside it (audit M6, PRP 0016): the folders cfucli keeps are made 700,
     *  once per run, and one that an older cfucli made is tightened the first time it is used. Windows keeps
     *  the profile's own ACL. */
    static void privateToOwner(Path p) throws IOException {
        if (!POSIX || !PRIVATE.add(p.toAbsolutePath())) return;
        var mode = PosixFilePermissions.fromString("rwx------");
        if (!Files.getPosixFilePermissions(p).equals(mode)) Files.setPosixFilePermissions(p, mode);
    }

    private Home() {}
}
