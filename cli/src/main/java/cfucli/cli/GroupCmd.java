package cfucli.cli;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import picocli.CommandLine.*;

/** Groups: the people who can see each other online and ask to connect. Joining is only by an
 *  invite code someone in the group hands you; nothing is sent by email. */
@Command(name = "group", description = "Create, join, list and leave groups (needs: cfucli login).",
        subcommands = {GroupListCmd.class, GroupCreateCmd.class, GroupInviteCmd.class, GroupJoinCmd.class,
                GroupMembersCmd.class, GroupShareCmd.class, GroupLeaveCmd.class})
public final class GroupCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;

    @Override
    public Integer call() {
        var l = new GroupListCmd();
        l.opts = opts;
        return l.call();
    }

    static JsonNode dir(CommonOpts opts, String op, Map<String, Object> args) {
        var a = new LinkedHashMap<String, Object>(args);
        a.put("op", op);
        return opts.client().call("dir", a, Duration.ofSeconds(30));
    }
}

@Command(name = "list", description = "Your groups.")
final class GroupListCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;

    @Override
    public Integer call() {
        var r = GroupCmd.dir(opts, "groups", Map.of());
        if (opts.json) {
            Out.json(r);
            return 0;
        }
        if (!r.path("groups").elements().hasNext()) {
            Out.line("No groups yet: cfucli group create <name>, or cfucli group join <code>.");
            return 0;
        }
        for (var g : r.path("groups")) {
            Out.line(Out.pad(g.path("name").asText(), 24) + g.path("members").asInt() + " member(s)"
                    + (g.path("owner").asBoolean() ? ", you own it" : "")
                    + (g.path("shared").asBoolean() ? "" : ", this machine not shared (cfucli group share " + g.path("name").asText() + ")"));
        }
        return 0;
    }
}

@Command(name = "create", description = "Make a new group; you own it and this machine is in it.")
final class GroupCreateCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;

    @Parameters(index = "0", description = "the group's name")
    String name;

    @Override
    public Integer call() {
        var r = GroupCmd.dir(opts, "groupCreate", Map.of("name", name));
        if (opts.json) Out.json(r);
        else Out.line("Created \"" + r.path("group").path("name").asText() + "\". Invite people with: cfucli group invite " + name);
        return 0;
    }
}

@Command(name = "invite", description = "Make an invite code to hand to someone (by chat, in person).")
final class GroupInviteCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;

    @Parameters(index = "0", description = "the group")
    String group;

    @Option(names = "--hours", description = "how long the code works (default: ${DEFAULT-VALUE})")
    int hours = 24;

    @Option(names = "--uses", description = "how many people may use it; 0 = any number until it expires (default: ${DEFAULT-VALUE})")
    int uses = 1;

    @Override
    public Integer call() {
        var r = GroupCmd.dir(opts, "invite", Map.of("group", group, "hours", hours, "uses", uses));
        if (opts.json) {
            Out.json(r);
            return 0;
        }
        Out.line("Invite code for \"" + r.path("group").asText() + "\":  " + r.path("code").asText());
        Out.line("They run:  cfucli group join " + r.path("code").asText() + "   (works until " + Out.time(r.path("expiresAt").asLong())
                + (uses == 0 ? ", any number of people)" : uses == 1 ? ", once)" : ", " + uses + " times)"));
        return 0;
    }
}

@Command(name = "join", description = "Join a group with the invite code someone gave you.")
final class GroupJoinCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;

    @Parameters(index = "0", description = "the invite code, e.g. KX7-4PQ")
    String code;

    @Override
    public Integer call() {
        var r = GroupCmd.dir(opts, "join", Map.of("code", code));
        if (opts.json) Out.json(r);
        else Out.line("Joined \"" + r.path("group").path("name").asText() + "\". See who is there: cfucli online");
        return 0;
    }
}

@Command(name = "members", description = "Who is in a group, and who is online.")
final class GroupMembersCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;

    @Parameters(index = "0", description = "the group")
    String group;

    @Override
    public Integer call() {
        var r = GroupCmd.dir(opts, "members", Map.of("group", group));
        if (opts.json) {
            Out.json(r);
            return 0;
        }
        for (var m : r.path("members")) {
            Out.line(Out.pad(m.path("email").asText(), 36) + (m.path("online").asBoolean() ? "online " : "       ")
                    + (m.path("owner").asBoolean() ? "owner " : "") + (m.path("you").asBoolean() ? "(you)" : ""));
        }
        return 0;
    }
}

@Command(name = "share", description = "Put this machine in a group (or take it out with 'off'), so requests to you can ring here.")
final class GroupShareCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;

    @Parameters(index = "0", description = "the group")
    String group;

    @Parameters(index = "1", arity = "0..1", description = "on or off (default: ${DEFAULT-VALUE})")
    String value = "on";

    @Override
    public Integer call() {
        var on = !value.equalsIgnoreCase("off");
        var r = GroupCmd.dir(opts, "share", Map.of("group", group, "on", on));
        if (opts.json) Out.json(r);
        else Out.line(on ? "This machine is now in \"" + r.path("group").asText() + "\"." : "This machine is out of \"" + r.path("group").asText() + "\".");
        return 0;
    }
}

@Command(name = "leave", description = "Leave a group (an owner who leaves hands it to the longest-standing member).")
final class GroupLeaveCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;

    @Parameters(index = "0", description = "the group")
    String group;

    @Override
    public Integer call() {
        var r = GroupCmd.dir(opts, "leave", Map.of("group", group));
        if (opts.json) Out.json(r);
        else Out.line("Left \"" + r.path("group").asText() + "\".");
        return 0;
    }
}
