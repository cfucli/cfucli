package cfucli.node;

import module java.base;
import leasegate.transport.win.Win32;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** Audit H3: another process of the same user, here this test, cannot read the memory of a hardened process, cannot give
 *  itself the right back, and can still do what cfucli itself needs of a node: see who runs it and since when, wait for it
 *  and end it. The plain JVM next to it shows each of those opens succeeding without the DACL. */
class ProcessDaclTest {

    static final int TERMINATE = 0x1, VM_READ = 0x10, VM_WRITE = 0x20, DUP_HANDLE = 0x40, CREATE_THREAD = 0x2, QUERY_INFORMATION = 0x400,
            LIMITED = 0x1000, SYNCHRONIZE = 0x100000, WRITE_DAC = 0x40000, READ_CONTROL = 0x20000;

    static MethodHandle openProcess;
    static MethodHandle closeHandle;

    @BeforeAll
    static void bind() {
        Assumptions.assumeTrue(System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win"), "Windows only");
        var lib = SymbolLookup.libraryLookup("kernel32.dll", Arena.global());
        openProcess = Win32.downcall(lib, "OpenProcess", FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
        closeHandle = Linker.nativeLinker().downcallHandle(lib.find("CloseHandle").orElseThrow(), FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
    }

    /** The error of an OpenProcess with these rights: 0 when it opened. */
    static int open(long pid, int rights) throws Throwable {
        try (var arena = Arena.ofConfined()) {
            var capture = Win32.newCaptureSegment(arena);
            var h = (MemorySegment) openProcess.invoke(capture, rights, 0, (int) pid);
            if (h.address() == 0) return Win32.lastErrorFrom(capture);
            closeHandle.invoke(h);
            return 0;
        }
    }

    static Process start(String main) throws Exception {
        var java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        var p = new ProcessBuilder(java, "--enable-native-access=ALL-UNNAMED", "-cp", System.getProperty("java.class.path"), main)
                .redirectErrorStream(true).start();
        var line = new BufferedReader(new InputStreamReader(p.getInputStream())).readLine();
        assertNotNull(line, "the child said nothing");
        return p;
    }

    @Test
    void anOrdinaryJvmCanBeReadAndTheHardenedOneCannot() throws Throwable {
        var plain = start(IdleJvm.class.getName());
        var hard = start(HardenedIdleJvm.class.getName());
        try {
            for (var right : new int[] {VM_READ, VM_WRITE, DUP_HANDLE, CREATE_THREAD, WRITE_DAC})
                assertEquals(0, open(plain.pid(), right), "control: the plain JVM opens with 0x" + Integer.toHexString(right));
            for (var right : new int[] {VM_READ, VM_WRITE, CREATE_THREAD, WRITE_DAC, READ_CONTROL})
                assertEquals(5, open(hard.pid(), right), "access denied for 0x" + Integer.toHexString(right));
            for (var right : new int[] {QUERY_INFORMATION, LIMITED, SYNCHRONIZE, TERMINATE, DUP_HANDLE})
                assertEquals(0, open(hard.pid(), right), "still allowed: 0x" + Integer.toHexString(right));
        } finally {
            plain.destroyForcibly();
            hard.destroyForcibly();
        }
    }

    /** What the rest of cfucli asks of a node it does not own (NodePeer: user, start time; the take-over: ending it). */
    @Test
    void theHardenedProcessIsStillIdentifiableWaitableAndEndable() throws Exception {
        var hard = start(HardenedIdleJvm.class.getName());
        try {
            var info = ProcessHandle.of(hard.pid()).orElseThrow().info();
            assertEquals(ProcessHandle.current().info().user(), info.user(), "NodePeer needs the user");
            assertTrue(info.startInstant().isPresent(), "and the start time");
            assertTrue(info.command().isPresent(), "and the program");
            assertTrue(ProcessHandle.of(hard.pid()).orElseThrow().destroy(), "the user can end it");
            assertTrue(hard.waitFor(20, TimeUnit.SECONDS), "and it ended");
        } finally {
            hard.destroyForcibly();
        }
    }

    @Test
    void theSddlNamesTheUserAndSwitchesOffTheOwnersImplicitRights() {
        var sddl = ProcessDacl.sddl("S-1-5-21-1");
        assertEquals("D:P(A;;0x101441;;;S-1-5-21-1)(A;;;;;OW)", sddl);
    }

    @Test
    void aDeveloperRunAndATestAreNotHardenedAndAPropertyOverrides() {
        assertFalse(ProcessDacl.releaseRun(), "classes folder, test framework: not a release run");
        assertFalse(ProcessDacl.wanted(null, false));
        assertTrue(ProcessDacl.wanted(null, true));
        assertTrue(ProcessDacl.wanted("true", false));
        assertFalse(ProcessDacl.wanted("false", true));
        ProcessDacl.applyIfRelease("test");
        assertFalse(ProcessDacl.applied(), "this test JVM was left alone");
    }
}
