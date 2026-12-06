package cfucli.relay;

import datapotter.datahelper.Data;

/** This machine's sign-in at a rendezvous: what {@code cfucli login} got back, kept in the vault.
 *  The token is the machine's only credential there; the
 *  rendezvous keeps just its hash. */
@Data
public final class Account extends Account_A {
    String url;
    String token;
    String email;
    String userId;
    String machineId;
    String machine;
    /** The web address of the person's Google profile picture, as of the last sign-in. */
    String picture;
}
