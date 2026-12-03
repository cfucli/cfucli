package cfucli.relay;

import module java.base;

/** {@code ~/cfucli/account.json}. Absent means not signed in, which is a normal state, not an error:
 *  an anonymous machine still hosts and joins by session id and password. */
public final class AccountStore {

    public static final String FILE = "account.json";

    public static Path path() {
        return Home.file(FILE);
    }

    public static Optional<Account> load() {
        var p = path();
        if (!Files.exists(p)) return Optional.empty();
        try {
            var n = LocalWire.parse(Files.readString(p, StandardCharsets.UTF_8));
            var a = new Account();
            for (var f : Account.FIELDS) {
                var v = n.path(f.name());
                if (v.isTextual()) a.setPropertyByName(f.name(), v.asText());
            }
            return TransportFactory.has(a.token()) && TransportFactory.has(a.url()) ? Optional.of(a) : Optional.empty();
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    public static void save(Account a) {
        var n = LocalWire.obj();
        for (var f : Account.FIELDS) {
            var v = a.getPropertyByName(f.name());
            if (v != null) n.put(f.name(), v.toString());
        }
        try {
            var tmp = path().resolveSibling(FILE + ".tmp");
            Files.writeString(tmp, n.toPrettyString(), StandardCharsets.UTF_8);
            Files.move(tmp, path(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot write " + path(), e);
        }
    }

    public static void delete() {
        try {
            Files.deleteIfExists(path());
        } catch (IOException e) {
            throw new UncheckedIOException("cannot delete " + path(), e);
        }
    }

    /** Changes when the file is written or removed, so a running node notices a login or logout
     *  done by the cli without being told. */
    public static long stamp() {
        try {
            return Files.exists(path()) ? Files.getLastModifiedTime(path()).toMillis() : 0;
        } catch (IOException e) {
            return 0;
        }
    }

    private AccountStore() {}
}
