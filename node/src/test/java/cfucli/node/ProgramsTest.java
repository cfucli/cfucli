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
    void aProgramIsPlacedOnlyAfterAYesAndATextFileNeverAsks() throws Exception {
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
                Files.writeString(src.resolve("notes.txt"), "hello");
                var out = dir.resolve("out");
                Files.createDirectories(out);
                var no = pair[0].mover.put(src.resolve("setup.exe").toString(), out.resolve("setup.exe").toString(), "relay", false, Duration.ofSeconds(20));
                assertFalse(no.path("ok").asBoolean(), no.toString());
                assertFalse(Files.exists(out.resolve("setup.exe")), "refused: not placed");
                var txt = pair[0].mover.put(src.resolve("notes.txt").toString(), out.resolve("notes.txt").toString(), "relay", false, Duration.ofSeconds(20));
                assertTrue(txt.path("ok").asBoolean(), txt.toString());
                assertEquals(List.of("setup.exe"), asked, "only the program was asked about");
                answer.set(true);
                var yes = pair[0].mover.put(src.resolve("setup.exe").toString(), out.resolve("setup.exe").toString(), "relay", false, Duration.ofSeconds(20));
                assertTrue(yes.path("ok").asBoolean(), yes.toString());
                assertTrue(Files.exists(out.resolve("setup.exe")));
            } finally {
                pair[0].close();
                pair[1].close();
            }
        } finally {
            System.setProperty("user.home", home);
        }
    }
}
