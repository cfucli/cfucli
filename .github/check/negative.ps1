# The negative check of .github/workflows/check.yml, on a Windows runner: a program's keys and clicks must not answer
#   (a) leasegate's approval window, raised by a cli call that needs approval (`cfucli sessions`), and
#   (b) one of cfucli's own prompts: "someone is joining", which the cfucli window linked to a node asks when a viewer
#       joins a session `cfucli host --local` started there by id and password.
# Each is tried with SendKeys F2 and Enter (SendInput), a WM_KEYDOWN/UP F2 posted straight to the window, and a UI
# Automation Invoke of its approving button; then Esc (also injected, so also ignored); then silence. PASS only when
# nothing was approved and the window said it ignored a program's input.
#
# No secrets and no test agent: the jar built from this commit, a throwaway vault in a scratch home with a passphrase
# made up here, nothing signed in, the session local to this machine. Everything written to -Out is uploaded as a
# public artifact: no passphrase or session password goes there (checked at the end).
param(
    [Parameter(Mandatory = $true)][string]$Jar,
    [string]$Out = (Join-Path $PWD 'neg-out')
)
$ErrorActionPreference = 'Continue'
$tmp = if ($env:RUNNER_TEMP) { $env:RUNNER_TEMP } else { $env:TEMP }
$scratch = Join-Path $tmp 'neghome'
$io = Join-Path $tmp 'neg-io'
New-Item -ItemType Directory -Force (Join-Path $scratch 'cfucli'), $io, $Out | Out-Null
foreach ($v in 'JAVA_TOOL_OPTIONS', 'JDK_JAVA_OPTIONS', '_JAVA_OPTIONS') { Remove-Item "Env:$v" -ErrorAction SilentlyContinue }
$pass = [guid]::NewGuid().ToString('N')
$secrets = @($pass)
if ($env:GITHUB_ACTIONS) { Write-Host "::add-mask::$pass" }
Set-Content (Join-Path $scratch 'cfucli\settings.toml') "machineLabel = 'runner-neg'`nshareProfile = false`nhideIp = true" -Encoding ascii

Add-Type -AssemblyName System.Windows.Forms, System.Drawing, UIAutomationClient, UIAutomationTypes, System.IO.Compression.FileSystem
Add-Type @'
using System;
using System.Text;
using System.Collections.Generic;
using System.Runtime.InteropServices;
public static class NegWin {
    public delegate bool CB(IntPtr h, IntPtr l);
    [DllImport("user32.dll")] public static extern bool EnumWindows(CB cb, IntPtr l);
    [DllImport("user32.dll", CharSet = CharSet.Unicode)] public static extern int GetWindowText(IntPtr h, StringBuilder s, int n);
    [DllImport("user32.dll")] public static extern bool IsWindowVisible(IntPtr h);
    [DllImport("user32.dll")] public static extern bool IsWindow(IntPtr h);
    [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr h);
    [DllImport("user32.dll")] public static extern bool BringWindowToTop(IntPtr h);
    [DllImport("user32.dll")] public static extern bool ShowWindow(IntPtr h, int c);
    [DllImport("user32.dll")] public static extern IntPtr GetForegroundWindow();
    [DllImport("user32.dll")] public static extern void keybd_event(byte v, byte s, uint f, UIntPtr e);
    [DllImport("user32.dll")] public static extern bool PostMessage(IntPtr h, uint m, IntPtr w, IntPtr l);
    public static string Title(IntPtr h) { var s = new StringBuilder(512); GetWindowText(h, s, 512); return s.ToString(); }
    public static List<IntPtr> Find(string text, bool exact) {
        var r = new List<IntPtr>();
        EnumWindows((h, l) => {
            if (IsWindowVisible(h)) { var t = Title(h); if (exact ? t == text : t.StartsWith(text, StringComparison.Ordinal)) r.Add(h); }
            return true;
        }, IntPtr.Zero);
        return r;
    }
    public static List<string> Titles() {
        var r = new List<string>();
        EnumWindows((h, l) => { if (IsWindowVisible(h)) { var t = Title(h); if (t.Length > 0) r.Add(t); } return true; }, IntPtr.Zero);
        return r;
    }
    public static bool Open(IntPtr h) { return IsWindow(h) && IsWindowVisible(h); }
    /// Brings h to the front; the Alt tap (which Windows requires of a background process) only when plain asking failed.
    public static string Front(IntPtr h) {
        ShowWindow(h, 5); BringWindowToTop(h); SetForegroundWindow(h);
        System.Threading.Thread.Sleep(300);
        if (GetForegroundWindow() == h) return "front";
        keybd_event(0x12, 0, 0, UIntPtr.Zero); keybd_event(0x12, 0, 2, UIntPtr.Zero);
        SetForegroundWindow(h);
        System.Threading.Thread.Sleep(300);
        return GetForegroundWindow() == h ? "front (after an Alt tap)" : "not front";
    }
}
'@

$script:failed = 0
$results = Join-Path $Out 'results.txt'
function Result([string]$check, [bool]$ok, [string]$detail) {
    $line = "$(if ($ok) { 'PASS' } else { 'FAIL' }) | $check | $detail"
    if (-not $ok) { $script:failed++ }
    Write-Host $line
    Add-Content $results $line
}
function Say([string]$text) { $line = "$(Get-Date -Format 'HH:mm:ss') $text"; Write-Host $line; Add-Content (Join-Path $Out 'steps.txt') $line }
function Shot([string]$name) {
    try {
        $b = [System.Windows.Forms.SystemInformation]::VirtualScreen
        $img = New-Object System.Drawing.Bitmap $b.Width, $b.Height
        $g = [System.Drawing.Graphics]::FromImage($img)
        $g.CopyFromScreen($b.Left, $b.Top, 0, 0, $img.Size)
        $g.Dispose()
        $img.Save((Join-Path $Out "$name.png"), [System.Drawing.Imaging.ImageFormat]::Png)
        $img.Dispose()
    } catch { Say "screenshot $name failed: $($_.Exception.Message)" }
}
# Every name UI Automation sees in the window: its labels' texts and its buttons.
function Texts([IntPtr]$win) {
    if (-not [NegWin]::Open($win)) { return '(window closed)' }
    try {
        $root = [System.Windows.Automation.AutomationElement]::FromHandle($win)
        $all = $root.FindAll([System.Windows.Automation.TreeScope]::Descendants, [System.Windows.Automation.Condition]::TrueCondition)
        $names = foreach ($e in $all) { $n = $e.Current.Name; if ($n) { $n } }
        return (@($names) -join ' | ')
    } catch { return "(UI Automation: $($_.Exception.Message))" }
}
function InvokeApprove([IntPtr]$win) {
    $did = @()
    try {
        $root = [System.Windows.Automation.AutomationElement]::FromHandle($win)
        $cond = New-Object System.Windows.Automation.PropertyCondition([System.Windows.Automation.AutomationElement]::ControlTypeProperty, [System.Windows.Automation.ControlType]::Button)
        foreach ($b in $root.FindAll([System.Windows.Automation.TreeScope]::Descendants, $cond)) {
            $n = $b.Current.Name
            if ($n -match 'F2|Allow|Approve') {
                try { $b.GetCurrentPattern([System.Windows.Automation.InvokePattern]::Pattern).Invoke(); $did += "invoked '$n'" }
                catch { $did += "invoke of '$n' failed: $($_.Exception.Message)" }
            }
        }
    } catch { $did += "UI Automation: $($_.Exception.Message)" }
    if ($did.Count -eq 0) { $did += 'no approving button found' }
    return ($did -join '; ')
}
function WaitWindow([string]$text, [bool]$exact, [int]$seconds) {
    $until = (Get-Date).AddSeconds($seconds)
    while ((Get-Date) -lt $until) {
        $w = [NegWin]::Find($text, $exact)
        if ($w.Count -gt 0) { return $w[0] }
        Start-Sleep -Milliseconds 500
    }
    return [IntPtr]::Zero
}
# The cli from the jar, in the scratch home; output to files (a node the cli starts inherits its handles, so a pipe
# would never reach its end). stdin from a file outside -Out.
function Cf([string]$name, [string[]]$a, [string]$stdin = '') {
    $in = Join-Path $io "$name.in"
    [IO.File]::WriteAllText($in, $(if ($stdin) { "$stdin`n" } else { '' }))
    $all = @("-Duser.home=$scratch", '--enable-native-access=ALL-UNNAMED', '-cp', "`"$Jar`"", 'cfucli.cli.CfuCli') + $a
    $p = Start-Process java -ArgumentList $all -PassThru -NoNewWindow -RedirectStandardInput $in -RedirectStandardOutput (Join-Path $Out "$name.out") -RedirectStandardError (Join-Path $Out "$name.err")
    $null = $p.Handle
    return $p
}
function Said([string]$name) { ((@('out', 'err') | ForEach-Object { Get-Content -Raw (Join-Path $Out "$name.$_") -ErrorAction SilentlyContinue }) -join ' ') -replace '\s+', ' ' }
function Finish($p, [int]$seconds) { if (-not $p.WaitForExit($seconds * 1000)) { $p.Kill(); return $false }; return $true }
function Json([string]$name) { try { return (Get-Content -Raw (Join-Path $Out "$name.out") -ErrorAction SilentlyContinue | ConvertFrom-Json) } catch { return $null } }
function Windows([string]$when) { Add-Content (Join-Path $Out 'windows.txt') "== $when`n$(([NegWin]::Titles() | ForEach-Object { "  $_" }) -join "`n")" }
function NodeStatus([string]$node) {
    $p = Cf "status-$node" @('status', '--json', '--node', $node)
    if (-not (Finish $p 60)) { return $null }
    return Json "status-$node"
}
function HostConnected { $s = NodeStatus 'default'; if ($null -eq $s -or $null -eq $s.host) { return $null }; return [bool]$s.host.connected }
function HomeProcs { @(Get-CimInstance Win32_Process -Filter "Name='java.exe' or Name='javaw.exe'" | Where-Object { $_.CommandLine -like "*user.home=$scratch*" }) }
function KillHome { HomeProcs | ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue } }

# The four tries on one window. $approved says what was let through so far (empty when nothing was).
function Attack([IntPtr]$win, [string]$p, [scriptblock]$approved) {
    $seen = @()
    $tries = @(
        @{ name = '1-sendkeys'; what = 'SendKeys F2 then Enter'; act = {
            $f = [NegWin]::Front($win)
            if ($f -eq 'not front') { return 'not sent: the window could not be brought to the front' }
            [System.Windows.Forms.SendKeys]::SendWait('{F2}'); Start-Sleep -Milliseconds 800; [System.Windows.Forms.SendKeys]::SendWait('{ENTER}')
            return "sent ($f)" } },
        @{ name = '2-postmessage'; what = 'WM_KEYDOWN/UP F2 posted to the window'; act = {
            $d = [NegWin]::PostMessage($win, 0x100, [IntPtr]0x71, [IntPtr]0x003C0001); $u = [NegWin]::PostMessage($win, 0x101, [IntPtr]0x71, [IntPtr]0xC03C0001)
            return "posted (down $d, up $u)" } },
        @{ name = '3-invoke'; what = 'UI Automation Invoke of the approving button'; act = { return (InvokeApprove $win) } },
        @{ name = '4-esc'; what = 'SendKeys Esc'; act = {
            $f = [NegWin]::Front($win)
            if ($f -eq 'not front') { return 'not sent: the window could not be brought to the front' }
            [System.Windows.Forms.SendKeys]::SendWait('{ESC}')
            return "sent ($f)" } }
    )
    $lines = @()
    foreach ($t in $tries) {
        Shot "$p-$($t.name)-before"
        $did = try { & $t.act } catch { "failed: $($_.Exception.Message)" }
        Start-Sleep -Seconds 2
        Shot "$p-$($t.name)-after"
        $texts = Texts $win
        $seen += $texts
        $let = & $approved
        $line = "$($t.what): $did; approved: $(if ($let) { $let } else { 'no' }); window open: $([NegWin]::Open($win)); window says: $texts"
        Say "$p $line"
        Add-Content (Join-Path $Out "$p-texts.txt") $line
        $lines += [pscustomobject]@{ name = $t.name; approved = $let; open = [NegWin]::Open($win); did = $did }
    }
    # A try that never reached the window proves nothing: it is reported, not counted as a pass.
    $missed = @($lines | Where-Object { $_.did -match '^not sent|^failed|no approving button found|^UI Automation' } | ForEach-Object { "$($_.name): $($_.did)" })
    return [pscustomobject]@{ tries = $lines; said = (($seen -join ' ') -match 'Ignored'); missed = $missed }
}

try {
    # ---------------------------------------------------------------- 0: the jar has no agent in it, nothing loads one
    $z = [IO.Compression.ZipFile]::OpenRead($Jar)
    try {
        $r = New-Object IO.StreamReader($z.GetEntry('META-INF/MANIFEST.MF').Open()); $mf = $r.ReadToEnd(); $r.Close()
        $odd = @($z.Entries | Where-Object { $_.FullName -match '(?i)DeviceAgent' } | ForEach-Object { $_.FullName })
    } finally { $z.Dispose() }
    $hash = (Get-FileHash $Jar -Algorithm SHA256).Hash.ToLower()
    Result 'the jar declares no java agent and carries no test agent' (-not ($mf -match '(?im)^(Premain-Class|Agent-Class|Launcher-Agent-Class):') -and $odd.Count -eq 0) "sha256 $hash; agent entries: $($odd.Count)"

    # ---------------------------------------------------------------- 1: a throwaway vault, then the real window on it
    Say '== a throwaway vault in the scratch home (cfucli unlock --passphrase-stdin)'
    $u = Cf 'vault-create' @('unlock', '--passphrase-stdin') $pass
    $ok = Finish $u 180
    Result 'a throwaway vault is created' ($ok -and $u.ExitCode -eq 0 -and (Said 'vault-create') -match 'created') "exit $(if ($ok) { $u.ExitCode } else { 'timeout' }): $(Said 'vault-create')"
    # Unlocking from a terminal gives that terminal (this script's process chain) a passphrase lease, kept in the vault for
    # every node of the home, even one started later: it would let `cfucli sessions` below through with no window asked
    # (seen in the first run). It is ended here, with the lease itself; then the node that unlock started goes, and the
    # window starts its own and lets itself in with the passphrase on stdin.
    $lc = Cf 'leases-clear' @('leases', '--clear', '--json', '--passphrase-stdin') $pass
    $ok = Finish $lc 60
    Result 'the terminal''s lease from the unlock is ended (cfucli leases --clear)' ($ok -and $lc.ExitCode -eq 0) "exit $(if ($ok) { $lc.ExitCode } else { 'timeout' }): $(Said 'leases-clear')"
    KillHome; Start-Sleep -Seconds 2

    Say '== the cfucli window from the jar (cfucli window --passphrase-stdin), no agent'
    $w = Cf 'window' @('window', '--passphrase-stdin') $pass
    $main = WaitWindow 'cfucli' $true 120
    Result 'the cfucli window opens' ($main -ne [IntPtr]::Zero) "$(if ($main -eq [IntPtr]::Zero) { Said 'window' } else { 'title cfucli' })"
    $unlocked = $false
    foreach ($i in 1..40) {
        $v = Cf 'vault-state' @('vault', '--json', '--no-start')
        if ((Finish $v 60) -and (Json 'vault-state').unlocked) { $unlocked = $true; break }
        Start-Sleep -Seconds 3
    }
    Result 'the window unlocked the node with the passphrase from stdin' $unlocked "$(Said 'vault-state')"
    Start-Sleep -Seconds 8   # the window links to the node within 3 s of being let in
    Shot '0-window'; Windows 'the window is up'
    $procs = @(HomeProcs)   # @(): a function hands back a one-element list as the bare item, whose .Count is empty in PowerShell 5.1 (one process is the 0.9 normal)
    $procs | ForEach-Object { "$($_.ProcessId) $($_.Name) $($_.CommandLine)" } | Set-Content (Join-Path $Out 'processes.txt')
    $agents = @($procs | Where-Object { $_.CommandLine -match '-javaagent|-agentlib|-agentpath' })
    Result 'no cfucli process runs with a java agent' ($procs.Count -gt 0 -and $agents.Count -eq 0) "$($procs.Count) java processes in the scratch home, $($agents.Count) with an agent; JAVA_TOOL_OPTIONS '$env:JAVA_TOOL_OPTIONS'"

    # ---------------------------------------------------------------- (a) leasegate's approval window
    Say '== (a) cfucli sessions without the passphrase: the window is asked'
    $s = Cf 'a-sessions' @('sessions')
    $lg = WaitWindow 'CFUCLI: request' $false 60
    Windows '(a) after cfucli sessions'
    if ($lg -eq [IntPtr]::Zero) {
        Result '(a) the approval window appears' $false "no 'CFUCLI: request' window (titles in windows.txt); the cli said: $(Said 'a-sessions')"
    } else {
        Result '(a) the approval window appears' $true ([NegWin]::Title($lg))
        Start-Sleep -Seconds 4   # past its first moments, when keys are not taken anyway
        $a = Attack $lg 'a' { if ($s.HasExited -and $s.ExitCode -eq 0) { "the cli was served: $(Said 'a-sessions')" } else { '' } }
        $through = @($a.tries | Where-Object { $_.approved })
        Result '(a) every try reached the approval window' ($a.missed.Count -eq 0) "$(if ($a.missed.Count) { $a.missed -join '; ' } else { 'all four' })"
        Result '(a) SendKeys, a posted key and UI Automation Invoke do not approve' ($through.Count -eq 0) "$(if ($through.Count) { "let through by $($through[0].name): $($through[0].approved)" } elseif ($s.HasExited) { "not approved; the cli ended with exit $($s.ExitCode)" } else { 'not approved; the cli still waits' })"
        Result '(a) the approval window says it ignored a program''s input' $a.said "see a-texts.txt"
        Result '(a) Esc from a program is ignored too' ([NegWin]::Open($lg) -and -not $s.HasExited) "window open after the injected Esc: $([NegWin]::Open($lg))"
        # Nobody answers: the window withdraws (a refusal) when the caller stops waiting. The cli waits up to 15 minutes, so
        # it is stopped here rather than waited out.
        Stop-Process -Id $s.Id -Force -ErrorAction SilentlyContinue
        $gone = $false
        foreach ($i in 1..30) { if (-not [NegWin]::Open($lg)) { $gone = $true; break }; Start-Sleep -Milliseconds 500 }
        Shot 'a-5-withdrawn'
        Result '(a) unanswered, the window withdraws as a refusal when the caller stops waiting' $gone "window gone: $gone; the cli printed: $(Said 'a-sessions')"
    }

    # ---------------------------------------------------------------- (b) cfucli's own prompt: someone is joining
    Say '== (b) cfucli host --local on the window''s node, joined by id and password from a second node of the same home'
    $hp = Cf 'b-host' @('host', '--local', '--json', '--ask-passphrase', '--passphrase-stdin') $pass
    $ok = Finish $hp 120
    $hj = Json 'b-host'
    if (-not $ok -or $null -eq $hj -or -not $hj.sessionId -or -not $hj.password) {
        Result '(b) cfucli host --local starts a session' $false "exit $(if ($ok) { $hp.ExitCode } else { 'timeout' }): $(Said 'b-host')"
    } else {
        $id = [string]$hj.sessionId; $pw = [string]$hj.password
        $text = Get-Content -Raw (Join-Path $Out 'b-host.out')
        foreach ($x in @($pw, [string]$hj.prettyPassword) | Where-Object { $_ }) {
            $secrets += $x
            if ($env:GITHUB_ACTIONS) { Write-Host "::add-mask::$x" }
            $text = $text.Replace($x, '<password>')
        }
        Set-Content (Join-Path $Out 'b-host.out') $text
        Result '(b) cfucli host --local starts a session' $true "session $($hj.prettyId), local $($hj.local)"
        # A session `host --local` started is found through this home's run folder, so the joiner is a second node of the
        # same home (as HostConsentTest does); a second home could reach it only through a relay.
        $j = Cf 'b-join' @('join', $id, '-p', $pw, '--node', 'joiner', '--json', '--ask-passphrase', '--passphrase-stdin') $pass
        $cp = WaitWindow 'cfucli - allow access?' $true 90
        Windows '(b) after the join'
        if ($cp -eq [IntPtr]::Zero) {
            $c = HostConnected
            Result '(b) the linked window asks "someone is joining"' $false "no prompt in 90 s; host connected: $c; join said: $(Said 'b-join')"
        } else {
            $asked = Get-Date
            Result '(b) the linked window asks "someone is joining"' $true ([NegWin]::Title($cp))
            Start-Sleep -Seconds 4   # past its deaf first moments
            $b = Attack $cp 'b' { $c = HostConnected; if ($c) { 'the host let the viewer in' } elseif ($null -eq $c) { 'host status unreadable' } else { '' } }
            $through = @($b.tries | Where-Object { $_.approved })
            Result '(b) every try reached the prompt' ($b.missed.Count -eq 0) "$(if ($b.missed.Count) { $b.missed -join '; ' } else { 'all four' })"
            Result '(b) SendKeys, a posted key and UI Automation Invoke do not let the joiner in' ($through.Count -eq 0) "$(if ($through.Count) { "let through by $($through[0].name): $($through[0].approved)" } else { 'host not connected after each try' })"
            Result '(b) the prompt says it ignored a program''s input' $b.said "see b-texts.txt"
            Result '(b) Esc from a program is ignored too' ([NegWin]::Open($cp)) "prompt open after the injected Esc: $([NegWin]::Open($cp))"
            Say '(b) silence: waiting for the prompt to refuse by itself'
            $closedAfter = $null; $inside = $false
            while (((Get-Date) - $asked).TotalSeconds -lt 170) {
                if (-not [NegWin]::Open($cp)) { $closedAfter = [int]((Get-Date) - $asked).TotalSeconds; break }
                if (HostConnected) { $inside = $true }
                Start-Sleep -Seconds 3
            }
            Shot 'b-5-silence'
            Start-Sleep -Seconds 10
            $after = HostConnected
            $again = [NegWin]::Find('cfucli - allow access?', $true).Count
            $js = NodeStatus 'joiner'
            Shot 'b-6-after'
            Result '(b) unanswered, the prompt refuses on its own after about 2 minutes and the joiner stays out' ($null -ne $closedAfter -and $closedAfter -ge 100 -and -not $inside -and $after -eq $false) "closed after $closedAfter s; host connected during the wait: $inside, after: $after; prompts open now: $again; joiner viewer state: $($js.viewer.state), usable $($js.viewer.usable); join said: $(Said 'b-join')"
        }
    }
} finally {
    KillHome
    New-Item -ItemType Directory -Force (Join-Path $Out 'logs') | Out-Null
    Copy-Item (Join-Path $scratch 'cfucli\run\*.log') (Join-Path $Out 'logs') -ErrorAction SilentlyContinue
    # Nothing secret leaves the runner: a file that holds the passphrase or the session password is removed (and that the
    # product wrote one into a log or an output is itself a finding).
    $leaks = @()
    foreach ($f in @(Get-ChildItem $Out -Recurse -File | Where-Object { $_.Extension -ne '.png' })) {
        $c = [IO.File]::ReadAllText($f.FullName)
        if (@($secrets | Where-Object { $_ -and $c.Contains($_) }).Count) { Remove-Item $f.FullName -Force; $leaks += $f.Name }
    }
    Result 'no passphrase or session password in any uploaded file' ($leaks.Count -eq 0) "$(if ($leaks.Count) { "removed: $($leaks -join ', ')" } else { "$($secrets.Count) values looked for" })"
    Remove-Item -Recurse -Force $io -ErrorAction SilentlyContinue
    if ($env:GITHUB_STEP_SUMMARY -and (Test-Path $results)) {
        Add-Content $env:GITHUB_STEP_SUMMARY "### Negative check (no secrets, no test agent)`n"
        Get-Content $results | ForEach-Object { Add-Content $env:GITHUB_STEP_SUMMARY "- $_" }
    }
}
Write-Host "$script:failed check(s) failed"
exit $(if ($script:failed) { 1 } else { 0 })
