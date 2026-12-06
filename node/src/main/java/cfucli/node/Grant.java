package cfucli.node;

import module java.base;

/** The answer to a contact's knock: refused, this visit, a lease, or a lease kept with the passphrase (at most a year). A
 *  kept grant carries the passphrase typed with it; the node checks it before keeping it. */
public record Grant(boolean allowed, Duration lease, boolean standing, char[] passphrase) {

    public static final Grant DENY = new Grant(false, null, false, null), ONCE = new Grant(true, null, false, null);

    public static Grant lease(Duration d) {
        return new Grant(true, d, false, null);
    }

    /** A lease kept with the passphrase, for at most a year. */
    public static Grant standing(Duration lease, char[] passphrase) {
        return new Grant(true, lease, true, passphrase);
    }
}
