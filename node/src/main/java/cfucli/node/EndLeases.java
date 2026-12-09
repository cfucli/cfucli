package cfucli.node;

import module java.base;

/** Exit cfucli ends every approval in every node of this home, shared ones too (audit M8: an approval outlived Exit,
 *  and a person who used Exit as the off switch found an agent still let in an hour later). It needs no node and no
 *  key: the shared state goes, and with it everything sealed under it, and every node that held a lease ends its own
 *  at its next check. A crash or a restart keeps them, as the user chose. */
public final class EndLeases {

    public static void everywhere() {
        SharedLeaseState.drop();
        SharedLeases.clearAll(null);
    }

    private EndLeases() {}
}
