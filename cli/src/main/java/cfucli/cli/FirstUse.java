package cfucli.cli;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;

/** Request and approve by email or name: the comparison of machine keys before the first session (audit N3), and what
 *  is said about the contact afterwards. */
final class FirstUse {

    /** The node stops before a session with a key not verified yet and sends both fingerprints and a ticket. They are
     *  printed, the person at the terminal says whether they match what the other person read out, and the ticket goes
     *  back with the answer. Without a terminal, {@code unverified} goes on for a first meeting and the contact stays
     *  marked not verified; a new key for someone already pinned always needs a person. Null when stopped. */
    static JsonNode compare(CommonOpts opts, String verb, JsonNode r, boolean unverified, Duration then) {
        if (!r.path("compare").asBoolean(false)) return r;
        var who = r.path("who").asText();
        var state = r.path("state").asText();
        Out.err("");
        switch (state) {
            case "other" -> Out.err("A machine with a NEW key answered for " + who + ". " + r.path("pinnedAs").asText() + " is pinned with "
                    + r.path("pinnedKey").asText() + ": this is another machine of theirs, or someone in the middle.");
            case "unverified" -> Out.err(who + " is pinned, but the keys were never compared.");
            default -> Out.err("First connection with " + who + ".");
        }
        Out.err("Before the session starts, compare machine keys with them on a call or in a chat you trust:");
        Out.err("  their machine  " + r.path("theirKey").asText());
        Out.err("  this machine   " + r.path("yourKey").asText());
        var args = new LinkedHashMap<String, Object>(Map.of("ticket", r.path("ticket").asText()));
        var c = System.console();
        if (c != null && c.isTerminal() && !opts.stdin) {
            var said = c.readLine("Type yes if both match what they read to you (anything else stops): ");
            if (said != null && said.strip().equalsIgnoreCase("yes")) {
                // it makes a verified contact: the passphrase, as cfucli contact verify asks it (re-audit 2, R2-3)
                var pass = Passphrase.ask("Passphrase (marks " + who + " as verified): ", false);
                if (pass != null) {
                    args.put("confirmed", true);
                    args.put("passphrase", new String(pass));
                    Arrays.fill(pass, '\0');
                }
            }
        } else if (unverified && !state.equals("other")) {
            args.put("unverified", true);
            Out.err("Going on without comparing (--unverified): the contact stays NOT VERIFIED, one session at a time, until"
                    + " you compare and run: cfucli contact verify \"" + who + "\"");
        } else {
            Out.err("Nobody at a terminal here to compare them: run this in a terminal"
                    + (state.equals("other") ? "." : ", or pass --unverified to go on with the contact kept as not verified."));
        }
        var out = opts.client().call(verb, args, then);
        if (out.path("stopped").asBoolean(false)) {
            Out.err("Stopped: no session was started with " + who + ".");
            return null;
        }
        return out;
    }

    static void print(JsonNode r) {
        var contact = r.path("contact").asText("");
        if (contact.isEmpty()) return;
        if (r.hasNonNull("pinError")) {
            Out.line("Their key could not be kept as a contact (" + r.path("pinError").asText() + "), so the next time is not checked.");
        } else if (r.path("verified").asBoolean(false)) {
            Out.line("Their machine is your contact " + contact + " (key " + r.path("theirKey").asText() + "), verified.");
        } else {
            Out.line("Their machine is your contact \"" + contact + "\", NOT VERIFIED: one session at a time and no approvals until you"
                    + " compare keys and run: cfucli contact verify \"" + contact + "\"");
        }
    }

    private FirstUse() {}
}
