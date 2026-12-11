# 000X proof: the window started from the jar with only -Duser.home=<scratch> keeps to that home. Windows runner, no secrets.
param([Parameter(Mandatory = $true)][string]$Jar, [string]$Out = (Join-Path $PWD 'uh-out'))
$ErrorActionPreference = 'Continue'
$tmp = if ($env:RUNNER_TEMP) { $env:RUNNER_TEMP } else { $env:TEMP }
$scratch = Join-Path $tmp 'uhhome'
New-Item -ItemType Directory -Force (Join-Path $scratch 'cfucli'), $Out | Out-Null
foreach ($v in 'JAVA_TOOL_OPTIONS', 'JDK_JAVA_OPTIONS', '_JAVA_OPTIONS') { Remove-Item "Env:$v" -ErrorAction SilentlyContinue }
$real = Join-Path $env:USERPROFILE 'cfucli'
function Snap { if (Test-Path $real) { @(Get-ChildItem $real -Recurse -Force -File | ForEach-Object { "$($_.FullName) $($_.Length) $($_.LastWriteTimeUtc.Ticks)" } | Sort-Object) } else { @() } }
$before = Snap
$pass = [guid]::NewGuid().ToString('N')
if ($env:GITHUB_ACTIONS) { Write-Host "::add-mask::$pass" }
Set-Content (Join-Path $scratch 'cfucli\settings.toml') "machineLabel = 'runner-uh'`nshareProfile = false`nhideIp = true" -Encoding ascii
$in = Join-Path $tmp 'uh.in'
[IO.File]::WriteAllText($in, "$pass`n")
$args1 = @("-Duser.home=$scratch", '--enable-native-access=ALL-UNNAMED', '-jar', "`"$Jar`"", 'console', '--node', 'x', '--passphrase-stdin')
$p = Start-Process java -ArgumentList $args1 -PassThru -NoNewWindow -RedirectStandardInput $in -RedirectStandardOutput (Join-Path $Out 'console.out') -RedirectStandardError (Join-Path $Out 'console.err')
$null = $p.Handle
$run = Join-Path $scratch 'cfucli\run'
$port = $null
$until = (Get-Date).AddSeconds(120)
while ((Get-Date) -lt $until -and -not $port) {
    $port = Get-ChildItem $run -Filter 'node-x*.json' -ErrorAction SilentlyContinue | Select-Object -First 1
    if (-not $port) { Start-Sleep -Seconds 2 }
}
Start-Sleep -Seconds 3
$procs = @(Get-CimInstance Win32_Process -Filter "Name='java.exe' or Name='javaw.exe'" | Where-Object { $_.CommandLine -like "*user.home=$scratch*" })
$all = @(Get-CimInstance Win32_Process -Filter "Name='java.exe' or Name='javaw.exe'")
$window = @($all | Where-Object { $_.CommandLine -match 'cfucli' -and $_.CommandLine -match '--node x' -and $_.ProcessId -ne $p.Id })
$windowOk = ($window.Count -gt 0) -and (@($window | Where-Object { $_.CommandLine -notlike "*user.home=$scratch*" }).Count -eq 0)
$after = Snap
$realChanged = (Compare-Object $before $after -ErrorAction SilentlyContinue)
$lines = @()
$lines += "scratch port file under <scratch>/cfucli/run: $([bool]$port) ($(@(Get-ChildItem $run -ErrorAction SilentlyContinue | ForEach-Object Name) -join ', '))"
$lines += "java processes of this home: $($procs.Count); other cfucli processes of node x: $($window.Count)"
$lines += "every other process's command line carries the scratch home: $windowOk"
$lines += "real ~/cfucli files before $($before.Count), after $($after.Count), changed: $([bool]$realChanged)"
$lines | ForEach-Object { Write-Host $_ }
$lines | Set-Content (Join-Path $Out 'result.txt')
foreach ($x in $all) { if ($x.CommandLine -match 'cfucli') { Add-Content (Join-Path $Out 'cmdlines.txt') ($x.CommandLine -replace [regex]::Escape($pass), '<pw>') } }
Get-ChildItem $run -Filter '*.log' -ErrorAction SilentlyContinue | Copy-Item -Destination $Out
$procs + $window | ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }
Stop-Process -Id $p.Id -Force -ErrorAction SilentlyContinue
if ($port -and $windowOk -and -not $realChanged) { Write-Host 'PASS'; exit 0 }
Write-Host 'FAIL'; exit 1
