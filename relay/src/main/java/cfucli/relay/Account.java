package cfucli.relay;

import datapotter.datahelper.Data;

/** This machine's sign-in at a rendezvous: what {@code cfucli login} got back, kept in
 *  {@code ~/cfucli/account.json}. The token is the machine's only credential there; the
 *  rendezvous keeps just its hash. */
@Data
public final class Account extends Account_A {
    String url;
    String token;
    String email;
    String userId;
    String machineId;
    String machine;
}
