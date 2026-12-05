package cfucli.relay;

import module java.base;

/** This machine's sign-in, kept in the vault ({@link Secrets}, name {@code account}). Absent means
 *  not signed in, or locked: an anonymous machine still hosts and joins by session id and password. */
public final class AccountStore {

    public static final String SECRET = "account";

    public static Optional<Account> load() {
        return Secrets.get(SECRET).map(m -> {
            var a = new Account();
            for (var f : Account.FIELDS) {
                var v = m.get(f.name());
                if (v != null) a.setPropertyByName(f.name(), v);
            }
            return a;
        }).filter(a -> TransportFactory.has(a.token()) && TransportFactory.has(a.url()));
    }

    public static void save(Account a) {
        var m = new LinkedHashMap<String, String>();
        for (var f : Account.FIELDS) {
            var v = a.getPropertyByName(f.name());
            if (v != null) m.put(f.name(), v.toString());
        }
        Secrets.put(SECRET, m);
    }

    public static void delete() {
        Secrets.remove(SECRET);
    }

    /** Changes when the sign-in is stored or removed, or the vault opens, so a running node notices. */
    public static long stamp() {
        return Secrets.stamp();
    }

    private AccountStore() {}
}
