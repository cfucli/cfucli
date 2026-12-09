package cfucli.cli;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import picocli.CommandLine.*;

/** Contacts: machines whose key you pinned, kept in the vault. Every change asks your passphrase. */
@Command(name = "contact", description = "Your contacts: machines whose key you pinned (needs: cfucli unlock).",
        subcommands = {ContactListCmd.class, ContactAddCmd.class, ContactVerifyCmd.class, ContactRenameCmd.class, ContactRemoveCmd.class,
                ContactNoteCmd.class, ContactSetCmd.class})
public final class ContactCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;

    @Override
    public Integer call() {
        var l = new ContactListCmd();
        l.opts = opts;
        return l.call();
    }

    /** One change, and the list that results. Only a change of who is trusted (pinning or forgetting
     *  a key, an approval) asks the passphrase; renaming, notes and hide-ip need only the open vault. */
    static int change(CommonOpts opts, Map<String, Object> args, String done) {
        return change(opts, "contact", args, done);
    }

    static int change(CommonOpts opts, String op, Map<String, Object> args, String done) {
        var a = new LinkedHashMap<String, Object>(args);
        if (op.equals("approvals") || Set.of("add", "remove", "verify").contains(String.valueOf(args.get("do")))) {
            var pass = Passphrase.ask("Passphrase: ", opts.stdin);
            if (pass == null) return Exits.USAGE;
            a.put("passphrase", new String(pass));
            Arrays.fill(pass, '\0');
        }
        var r = opts.client().call(op, a, Duration.ofMinutes(1));
        if (opts.json) Out.json(r);
        else Out.line(done);
        return 0;
    }

    static String hide(JsonNode c) {
        return c.path("hideIp").isNull() ? "default" : c.path("hideIp").asBoolean() ? "on" : "off";
    }
}

@Command(name = "list", description = "Your contacts, with each key's fingerprint.")
final class ContactListCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;

    @Override
    public Integer call() {
        var r = opts.client().call("contact", Map.of("do", "list"), Duration.ofSeconds(10));
        if (opts.json) {
            Out.json(r);
            return 0;
        }
        if (!r.path("contacts").elements().hasNext()) {
            Out.line("No contacts yet: cfucli contact add <name> --key <their key>  (they get it from: cfucli vault key)");
            return 0;
        }
        com.fasterxml.jackson.databind.JsonNode seen = null;
        try {
            seen = opts.client().call("presence", Map.of(), Duration.ofSeconds(15)).path("people");
        } catch (RuntimeException ignored) {
            // presence is a courtesy: the list is the same without it
        }
        for (var c : r.path("contacts")) {
            var who = seen == null ? null : seen.get(c.path("name").asText());
            var state = who == null ? "presence unknown" : who.path("online").asBoolean(false) ? "online" : "offline";
            var label = who == null || who.path("label").isMissingNode() ? "" : " " + who.path("label").asText();
            Out.line(Out.pad(c.path("name").asText(), 24) + c.path("fingerprint").asText() + "  " + state + label + "  hide-ip " + ContactCmd.hide(c)
                    + (c.path("verified").asBoolean(true) ? "" : "  NOT VERIFIED (compare the key, then: cfucli contact verify \"" + c.path("name").asText() + "\")")
                    + (c.path("notes").asText().isBlank() ? "" : "  " + c.path("notes").asText()));
        }
        return 0;
    }
}

@Command(name = "add", description = "Pin a machine's key under a name. Compare the fingerprint with them on a call.")
final class ContactAddCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;
    @Parameters(index = "0", description = "the name you give the contact") String name;
    @Option(names = "--key", required = true, description = "their machine key, as cfucli vault key printed it") String key;
    @Option(names = "--notes", description = "anything you want to remember") String notes;

    @Override
    public Integer call() {
        return ContactCmd.change(opts, Map.of("do", "add", "name", name, "key", key, "notes", notes == null ? "" : notes),
                "Pinned " + name + ". Check its fingerprint with them: cfucli contact list");
    }
}

/** A contact pinned on a first meeting by email or name is kept as not verified until its key was compared on a call
 *  (audit N3): until then it gets one session at a time and no lease or approval. */
@Command(name = "verify", description = "Mark a contact verified, after comparing its key with them on a call (asks your passphrase).")
final class ContactVerifyCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;
    @Parameters(index = "0", description = "the contact, as cfucli contact list shows it") String name;

    @Override
    public Integer call() {
        return ContactCmd.change(opts, Map.of("do", "verify", "name", name), "Marked " + name + " verified.");
    }
}

@Command(name = "rename", description = "Give a contact another name.")
final class ContactRenameCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;
    @Parameters(index = "0") String name;
    @Parameters(index = "1") String to;

    @Override
    public Integer call() {
        return ContactCmd.change(opts, Map.of("do", "rename", "name", name, "to", to), "Renamed " + name + " to " + to + ".");
    }
}

@Command(name = "remove", description = "Forget a contact and its key.")
final class ContactRemoveCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;
    @Parameters(index = "0") String name;

    @Override
    public Integer call() {
        return ContactCmd.change(opts, Map.of("do", "remove", "name", name), "Removed " + name + ".");
    }
}

@Command(name = "note", description = "Replace a contact's notes (empty clears them).")
final class ContactNoteCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;
    @Parameters(index = "0") String name;
    @Parameters(index = "1", arity = "0..1") String notes;

    @Override
    public Integer call() {
        return ContactCmd.change(opts, Map.of("do", "note", "name", name, "notes", notes == null ? "" : notes), "Notes saved.");
    }
}

@Command(name = "set", description = "Set hide-ip for a contact: on, off, or default (follow the global setting).")
final class ContactSetCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;
    @Parameters(index = "0") String name;
    @Parameters(index = "1", description = "hide-ip") String setting;
    @Parameters(index = "2", description = "on | off | default") String value;

    @Override
    public Integer call() {
        if (!"hide-ip".equals(setting) || !List.of("on", "off", "default").contains(value)) {
            Out.err("cfucli: usage: cfucli contact set <name> hide-ip on|off|default");
            return Exits.USAGE;
        }
        var a = new LinkedHashMap<String, Object>(Map.of("do", "hideIp", "name", name));
        if (!value.equals("default")) a.put("hideIp", value.equals("on"));
        return ContactCmd.change(opts, a, "hide-ip for " + name + ": " + value + ".");
    }
}
