package cfucli.cli;

import com.fasterxml.jackson.databind.JsonNode;

/** After request or approve: which contact the other machine is, and the first time, the two keys to compare. */
final class FirstUse {

    static void print(JsonNode r) {
        var contact = r.path("contact").asText("");
        if (contact.isEmpty()) return;
        if (!r.path("firstUse").asBoolean()) {
            Out.line("Their machine is your contact " + contact + " (key " + r.path("theirKey").asText() + "): checked.");
            return;
        }
        Out.line("");
        Out.line("First connection with this machine. Compare both keys with them on a call or in a chat you trust:");
        Out.line("  their machine  " + r.path("theirKey").asText());
        Out.line("  this machine   " + r.path("yourKey").asText());
        if (r.hasNonNull("pinError")) {
            Out.line("Their key could not be kept as a contact (" + r.path("pinError").asText() + "), so the next time is not checked.");
        } else {
            Out.line("Their key is now your contact \"" + contact + "\"; next time a different key for them is refused.");
        }
        Out.line("If either key differs, someone is in the middle: end now (cfucli end) and remove the contact (cfucli contact remove \""
                + contact + "\").");
    }

    private FirstUse() {}
}
