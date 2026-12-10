package cfucli.node;

import module java.base;
import leasegate.transport.LeasePlatform;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** 0.8.8, from real use: an AI agent's shell ran `cfucli connect` (cfucli < powershell < cmd < claude.exe < ...), the
 *  person pressed F2 in the approval window, and the call ended "not approved ... declined", again and again. The same
 *  chain is built here with real programs: a copy of cmd.exe named claude.exe with three shells of its own running
 *  (as Claude Code has), then cmd, then powershell, then the probe in its place of cfucli. Windows only.
 *  <p>
 *  What leasegate's window offers (its rows are leasegate's): claude.exe, with shells of its own, counts as a terminal
 *  host there, so its row cannot be picked; the rows above it (the terminal's shell, the test's own JVMs) can, and one
 *  of them is what a person picks. What the node does with each answer is cfucli's: an answer above the agent is held
 *  by the agent (it was refused as "declined"), an answer at or below it as chosen; the proof is presence (F2 while the
 *  person is present, else the passphrase), as for anyone on Windows. */
class AgentChainTest {

    record Row(int hop, String image, String category, int cap, boolean selectable) {}

    @Test
    void anAnswerAboveTheAgentIsHeldByTheAgent() throws Exception {
        Assumptions.assumeTrue(LeasePlatform.WINDOWS, "a copy of cmd.exe plays claude.exe");
        var dir = Files.createTempDirectory("agent-chain");
        var home = Files.createDirectories(dir.resolve("home"));
        var claude = Files.copy(Path.of(System.getenv("SystemRoot"), "System32", "cmd.exe"), dir.resolve("claude.exe"));
        var java = Path.of(System.getProperty("java.home"), "bin", "java.exe");
        var argfile = dir.resolve("probe-args.txt");
        Files.write(argfile, List.of("\"-Duser.home=" + slash(home) + "\"", "--enable-native-access=ALL-UNNAMED", "-cp",
                "\"" + slash(System.getProperty("java.class.path")) + "\"", AgentChainProbe.class.getName()));
        var script = dir.resolve("agent.cmd");
        var ping = "start \"\" /b cmd /c ping -n 15 127.0.0.1 >nul";
        Files.write(script, List.of("@echo off", ping, ping, ping,
                "cmd /c powershell -NoProfile -Command \"& '" + java + "' '@" + argfile + "'\""));
        var p = new ProcessBuilder(claude.toString(), "/c", script.toString()).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        var out = new String(p.getInputStream().readAllBytes()).lines().toList();
        assertTrue(p.waitFor(2, TimeUnit.MINUTES));
        var rows = out.stream().filter(l -> l.startsWith("row ")).map(l -> l.split(" "))
                .map(a -> new Row(Integer.parseInt(a[1]), a[2], a[3], Integer.parseInt(a[4]), Boolean.parseBoolean(a[5]))).toList();
        var said = String.join("\n", out);
        System.out.println(said);
        assertEquals(List.of("powershell.exe", "cmd.exe", "claude.exe"), rows.stream().limit(3).map(Row::image).toList(), said);
        assertEquals("agent 3", value(out, "agent"), "cfucli knows claude.exe for the agent: " + said);
        var agentRow = rows.get(2);
        // leasegate 0.5.1: an agent is judged by what it is, before its shells are counted, and breadth only shortens
        // (0.5 took claude.exe with shells of its own for a terminal host and greyed its row out: the user's report)
        assertEquals("AGENT_SESSION", agentRow.category(), "leasegate takes claude.exe for the agent: " + said);
        assertTrue(agentRow.selectable(), "so the window offers the agent's own row: " + said);
        assertEquals("proof PRESENCE", value(out, "proof"), "F2 while present, else the passphrase: " + said);
        for (var r : rows) {
            var f2 = value(out, "f2 " + r.hop());
            var expected = "f2 " + r.hop() + " allowed " + Math.min(r.hop(), 3);
            assertEquals(expected, f2, (r.hop() > 3 ? "above the agent: held by the agent, never refused" : "as chosen") + "\n" + said);
        }
        assertTrue(rows.stream().anyMatch(r -> r.hop() > 3 && r.selectable()), "a row above the agent is on offer: " + said);
    }

    static String value(List<String> out, String key) {
        return out.stream().filter(l -> l.equals(key) || l.startsWith(key + " ")).findFirst().orElse("(missing " + key + ")");
    }

    static String slash(Object p) {
        return p.toString().replace('\\', '/');
    }
}
