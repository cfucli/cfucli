package cfucli.node;

import module java.base;
import cfucli.relay.*;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** Item 70: a program or script put on this machine by the far end needs a yes from the person here. */
class ProgramsTest {

    @Test
    void namesAreJudgedCaseInsensitivelyAndByTheLastExtension() {
        for (var n : List.of("setup.EXE", "a.msi", "x.Bat", "fix.ps1", "m.psm1", "r.vbs", "t.js", "t.jar", "i.sh", "c.command", "A.app", "d.dmg", "p.pkg", "s.scr", "x.com", "l.lnk",
                "evil.exe.", "evil.exe ", "evil.exe::$DATA", "dir/sub\\run.cmd", "a.txt.exe"))
            assertTrue(Programs.is(n), n);
        for (var n : Arrays.asList("notes.txt", "a.exe.txt", "photo.png", "README", "archive.zip", ".gitignore", "x.", null, "exe"))
            assertFalse(Programs.is(n), String.valueOf(n));
    }

    /** One end with a scripted person; the far end puts files across. */
    @Test
    void anExecCapableVisitorGetsProgramsWithoutAPromptAndARestrictedOneNeedsAYes() throws Exception {
        var home = System.getProperty("user.home");
        var dir = Files.createTempDirectory("programs-test");
        System.setProperty("user.home", dir.toString());
        try {
            var asked = new ArrayList<String>();
            var answer = new AtomicBoolean(false);
            var pair = LoopEnd.pair(new Settings(), new Settings());
            pair[1].programAnswer = (name) -> { asked.add(name); return answer.get(); };
            try {
                var src = dir.resolve("src");
                Files.createDirectories(src);
                Files.writeString(src.resolve("setup.exe"), "MZ");
                var out = dir.resolve("out");
                Files.createDirectories(out);
                var s = src.resolve("setup.exe").toString();
                // may run commands: delivered, nobody asked
                var free = pair[0].mover.put(s, out.resolve("a.exe").toString(), "relay", false, Duration.ofSeconds(20));
                assertTrue(free.path("ok").asBoolean(), free.toString());
                assertEquals(List.of(), asked, "no prompt for a visitor who may exec");
                assertTrue(Files.exists(out.resolve("a.exe")));
                // may not: asked; no (or silence) refuses, yes delivers; a text file never asks
                pair[1].mayRun = false;
                var no = pair[0].mover.put(s, out.resolve("b.exe").toString(), "relay", false, Duration.ofSeconds(20));
                assertFalse(no.path("ok").asBoolean(), no.toString());
                assertFalse(Files.exists(out.resolve("b.exe")));
                Files.writeString(src.resolve("n.txt"), "hi");
                assertTrue(pair[0].mover.put(src.resolve("n.txt").toString(), out.resolve("n.txt").toString(), "relay", false, Duration.ofSeconds(20)).path("ok").asBoolean());
                assertEquals(List.of("setup.exe"), asked);
                answer.set(true);
                var yes = pair[0].mover.put(s, out.resolve("c.exe").toString(), "relay", false, Duration.ofSeconds(20));
                assertTrue(yes.path("ok").asBoolean(), yes.toString());
                assertTrue(Files.exists(out.resolve("c.exe")));
            } finally {
                pair[0].close();
                pair[1].close();
            }
        } finally {
            System.setProperty("user.home", home);
        }
    }

    /** A host with no window: nobody to ask, so a restricted visitor is refused and an exec-capable one is not. */
    @Test
    void headlessFollowsTheSameRule() {
        assertTrue(ProgramAsk.decide(true, () -> false));
        assertFalse(ProgramAsk.decide(false, () -> ConsentGate.PASSWORD_IS_CONSENT.allowProgram("s", "d")));
    }
}
