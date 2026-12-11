package cfucli.node;

import module java.base;

/** Whether a file name is a program or a script, by name alone (PRP 0016, item 70). A file the far end puts on this machine
 *  with such a name needs a specific yes from the person here, even when the visit is leased.
 *  <p>
 *  This is a speed bump, not a malware check: it looks at the name only, never inside the file. An archive that holds a
 *  program, a program renamed {@code .txt}, a script run by pasting its text into {@code exec}, and a file with no extension
 *  that a later command marks executable all pass. What it stops is the plain case: a visitor, or an agent, dropping
 *  {@code setup.exe} or {@code fix.ps1} on the machine with no person looking at it. */
public final class Programs {

    /** Lower case, without the dot. Executables, installers, scripts of the common shells and interpreters, shortcuts and
     *  macros that run something, and libraries a program loads. */
    static final Set<String> EXTENSIONS = Set.of(
            "exe", "msi", "msp", "mst", "msix", "msixbundle", "appx", "appxbundle", "bat", "cmd", "com", "scr", "pif", "cpl", "dll", "sys", "drv", "ocx",
            "ps1", "psm1", "psd1", "ps1xml", "vbs", "vbe", "js", "jse", "wsf", "wsh", "hta", "reg", "inf", "lnk", "url", "gadget", "application",
            "settingcontent-ms", "jar", "jnlp", "py", "pyw", "pyz", "pl", "rb", "php",
            "sh", "bash", "zsh", "ksh", "fish", "command", "run", "elf", "appimage", "desktop", "deb", "rpm", "apk",
            "app", "dmg", "pkg", "mpkg", "workflow", "action", "terminal", "scpt", "scptd", "osa", "wflow", "kext", "prefpane", "xpi", "crx");

    /** True when any of the names is a program by its name. */
    public static boolean any(String... names) {
        return Arrays.stream(names).anyMatch(Programs::is);
    }

    /** What Windows would see: an alternate data stream suffix, trailing dots and spaces dropped; the last extension decides
     *  ({@code a.exe.txt} is text, {@code a.txt.exe} is a program). */
    public static boolean is(String name) {
        if (name == null) return false;
        var n = name.replace('\\', '/');
        n = n.substring(n.lastIndexOf('/') + 1);
        var colon = n.indexOf(':');
        if (colon >= 0) n = n.substring(0, colon);
        n = n.stripTrailing();
        while (n.endsWith(".")) n = n.substring(0, n.length() - 1).stripTrailing();
        var dot = n.lastIndexOf('.');
        if (dot < 0) return false;
        return EXTENSIONS.contains(n.substring(dot + 1).toLowerCase(Locale.ROOT).strip());
    }

    private Programs() {}
}
