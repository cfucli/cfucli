package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import cfucli.relay.*;

/** The sign-in, relay usage and Drive, done inside the node because the tokens live in the vault
 *  here and are never handed to the cli. Storing a sign-in asks the passphrase: otherwise a remote
 *  shell could sign this machine into an account of its own. */
final class NodeAccount {

    final NodeVault vault;
    volatile DriveConnect drive;

    NodeAccount(NodeVault vault) {
        this.vault = vault;
    }

    JsonNode account(JsonNode a) {
        // Forgetting needs no passphrase: losing a sign-in grants nobody anything.
        if ("forget".equals(Wire.str(a, "do", "status"))) AccountStore.delete();
        if ("save".equals(Wire.str(a, "do", "status"))) {
            // Needs the vault open, not the passphrase again: signing in, out or refreshing the picture
            // is routine. What asks the passphrase again is what changes who is trusted (contacts,
            // approvals) or the passphrase itself.
            vault.require();
            var acc = new Account();
            for (var f : Account.FIELDS) {
                var v = Wire.str(a, f.name(), null);
                if (v != null) acc.setPropertyByName(f.name(), v);
            }
            AccountStore.save(acc);
        }
        var n = Wire.obj().put("unlocked", Secrets.unlocked());
        AccountStore.load().ifPresentOrElse(acc -> n.put("signedIn", true).put("email", acc.email()).put("machine", acc.machine()).put("url", acc.url()),
                () -> n.put("signedIn", false));
        return n;
    }

    JsonNode relayUsage() throws IOException, InterruptedException {
        var u = RelayQuota.fetch();
        return u.isEmpty() ? Wire.obj().put("none", true) : Wire.parse(RelayQuota.json(u.get()));
    }

    JsonNode drive(JsonNode a) throws IOException, GeneralSecurityException {
        return switch (Wire.str(a, "do", "status")) {
            case "start" -> {
                var acc = AccountStore.load().orElseThrow(() -> new IllegalStateException(
                        Secrets.unlocked() ? "sign in first (cfucli login); Drive is connected to the account you sign in with" : "cfucli is locked: run cfucli unlock"));
                drive = new DriveConnect(acc);
                yield Wire.obj().put("link", drive.start()).put("email", acc.email());
            }
            case "await" -> {
                var d = drive;
                if (d == null) throw new IllegalStateException("no Drive connection was started");
                d.await(Duration.ofMinutes(Wire.l(a, "minutes", 10)));
                drive = null;
                yield Wire.obj().put("connected", true);
            }
            case "forget" -> {
                DriveAuth.forget();
                yield Wire.obj().put("forgotten", true);
            }
            default -> {
                var missing = DriveAuth.missing();
                var n = Wire.obj().put("usable", missing == null);
                if (missing != null) n.put("missing", missing);
                yield n;
            }
        };
    }
}
