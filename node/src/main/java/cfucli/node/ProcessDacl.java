package cfucli.node;

import module java.base;
import cfucli.relay.Platform;
import leasegate.core.win.CurrentUserSid;
import leasegate.transport.win.Win32;

import static leasegate.transport.win.Kernel32.LocalFree;
import static leasegate.transport.win.Kernel32.lastError;
import static leasegate.transport.win.Kernel32.GetCurrentProcess;
import static leasegate.transport.win.Win32.newCaptureSegment;

/** Audit H3: on Windows another program of the same user may open this process and read its memory (the vault key, a typed
 *  passphrase) with ReadProcessMemory, because the default process security descriptor grants the owner everything. This
 *  replaces the process's DACL with one that grants the user only what looking at it and ending it needs: terminate, query
 *  (the image, the start time, the user, which NodePeer and the process tree read), wait, and duplicate a handle (the JDK opens
 *  every process with that right in ProcessHandle.of, measured: without it a node cannot be identified; it lets a program copy
 *  a handle this process holds, a pipe or file, not read its memory). No VM read or write, no thread
 *  creation, no suspend.
 *  <p>
 *  The owner of an object may always rewrite its DACL (WRITE_DAC) and read it, whatever the DACL says, so a same-user program
 *  could simply grant itself the rights back. The OWNER RIGHTS ACE ({@code OW}) with no rights switches that implicit grant
 *  off (Windows Vista and later), which is what makes this stick. The price: the user's own debugger cannot attach to this
 *  process, so it applies in a release build (run from a jar, no test classes, no agent or debugger) and not in a developer
 *  run or a test; {@code -Dcfucli.hardenProcess=true|false} decides when it must. Memory reads by a program with
 *  SeDebugPrivilege (an administrator, a debugger service) are outside what a DACL can stop. */
public final class ProcessDacl {

    /** TERMINATE | DUP_HANDLE (the JDK needs it for ProcessHandle.of on any process: measured, without it a node cannot be identified) | QUERY_INFORMATION | QUERY_LIMITED_INFORMATION | SYNCHRONIZE. */
    static final String RIGHTS = "0x101441";
    static final int DACL_SECURITY_INFORMATION = 4;

    static volatile boolean applied;

    /** True when this process is hardened (by {@link #applyIfRelease} or {@link #apply}). */
    public static boolean applied() {
        return applied;
    }

    /** Applies the DACL when this is a release run (see class doc); says on stderr when it could not. Never throws. */
    public static void applyIfRelease(String who) {
        try {
            if (!Platform.isWindows() || !wanted(System.getProperty("cfucli.hardenProcess"), releaseRun())) return;
            apply();
        } catch (Throwable t) {
            System.err.println("[" + who + "] could not restrict access to this process's memory: " + t);
        }
    }

    /** The explicit property wins; otherwise a release run. */
    static boolean wanted(String property, boolean release) {
        return property != null && !property.isBlank() ? Boolean.parseBoolean(property.strip()) : release;
    }

    /** Run from a jar (not a classes folder), no test framework on the class path, no agent or debugger. */
    static boolean releaseRun() {
        try {
            var here = ProcessDacl.class.getProtectionDomain().getCodeSource();
            if (here == null || !here.getLocation().getPath().endsWith(".jar")) return false;
            Class.forName("org.junit.platform.launcher.Launcher", false, ProcessDacl.class.getClassLoader());
            return false;
        } catch (ClassNotFoundException e) {
            return JvmAgents.actual() == JvmAgents.Source.NONE;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** The SDDL: a protected DACL, the user's rights, and nothing for the implicit owner. */
    static String sddl(String sid) {
        return "D:P(A;;" + RIGHTS + ";;;" + sid + ")(A;;;;;OW)";
    }

    /** Replaces this process's DACL. Windows only. */
    public static void apply() {
        // the command line of this very process cannot be read back once VM_READ is gone (even by itself): decide the agent question first
        JvmAgents.actual();
        try (var arena = Arena.ofConfined()) {
            var lib = SymbolLookup.libraryLookup("advapi32.dll", Arena.global());
            var convert = Win32.downcall(lib, "ConvertStringSecurityDescriptorToSecurityDescriptorW", FunctionDescriptor.of(
                    ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
            var setSecurity = Win32.downcall(lib, "SetKernelObjectSecurity", FunctionDescriptor.of(
                    ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
            var capture = newCaptureSegment(arena);
            var sdBox = arena.allocate(ValueLayout.ADDRESS);
            var text = arena.allocateFrom(sddl(CurrentUserSid.resolve()), StandardCharsets.UTF_16LE);
            if ((int) convert.invoke(capture, text, 1, sdBox, MemorySegment.NULL) == 0)
                throw lastError("ConvertStringSecurityDescriptorToSecurityDescriptorW", capture);
            var sd = sdBox.get(ValueLayout.ADDRESS, 0);
            try {
                var self = (MemorySegment) GetCurrentProcess.invoke();
                if ((int) setSecurity.invoke(capture, self, DACL_SECURITY_INFORMATION, sd) == 0)
                    throw lastError("SetKernelObjectSecurity", capture);
                applied = true;
            } finally {
                LocalFree.invoke(sd);
            }
        } catch (RuntimeException e) {
            throw e;
        } catch (Throwable t) {
            throw new IllegalStateException("cannot restrict this process: " + t, t);
        }
    }

    private ProcessDacl() {}
}
