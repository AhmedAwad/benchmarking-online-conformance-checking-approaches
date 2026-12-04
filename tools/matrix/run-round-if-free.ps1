# Guarded launcher for one E1 round on the laptop: starts run-matrix.ps1 only
# if the laptop is free, otherwise logs why and exits without starting.
#
#   powershell -File tools\matrix\run-round-if-free.ps1 -Round 1              # check, then run
#   powershell -File tools\matrix\run-round-if-free.ps1 -Round 1 -CheckOnly   # check and report only
#
# "Free" means all of:
#   - no java.exe running and no live round lock in <Out>\running.txt
#   - no keyboard/mouse input for -IdleMinutes
#   - mean CPU load over one minute below -MaxCpuPercent
#   - at least -MinFreeGb of memory available (the JVM takes a 12 GB heap)
#   - on AC power, with maximum processor state below 100% (turbo off: protocol)
#   - not later than -MaxLateMinutes after -NotAfter (a missed start is not made up)
# While the round runs the script keeps the system awake (no settings changed)
# and stops the round with run-matrix.ps1 -Stop after -MaxHours.
# Everything is logged to <Out>\scheduled-round-<n>.log.
param(
    [int]$Round = 1,
    [string]$Out = "results\e1v2",
    [switch]$CheckOnly,
    [int]$IdleMinutes = 10,
    [int]$MaxCpuPercent = 15,
    [double]$MinFreeGb = 14,
    [double]$MaxHours = 8,
    [string]$NotAfter = "",          # e.g. "22:00"; empty = no lateness check
    [int]$MaxLateMinutes = 20
)
$ErrorActionPreference = "Stop"
$root = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
Set-Location $root
New-Item -ItemType Directory -Force $Out | Out-Null
$log = Join-Path $Out "scheduled-round-$Round.log"
function Say([string]$m) {
    $line = "{0} {1}" -f (Get-Date -Format "yyyy-MM-dd HH:mm:ss"), $m
    Add-Content -Encoding utf8 -Path $log -Value $line
    Write-Output $line
}

Add-Type -AssemblyName System.Windows.Forms
Add-Type -Namespace OccBench -Name Win -MemberDefinition @'
[StructLayout(LayoutKind.Sequential)] public struct LASTINPUTINFO { public uint cbSize; public uint dwTime; }
[DllImport("user32.dll")] public static extern bool GetLastInputInfo(ref LASTINPUTINFO plii);
[DllImport("kernel32.dll")] public static extern uint GetTickCount();
[DllImport("kernel32.dll")] public static extern uint SetThreadExecutionState(uint esFlags);
'@

Say "---- check for round $Round (out $Out, checkOnly=$CheckOnly)"
$reasons = @()

# Windows Search indexer: taken down before the checks (it holds memory and
# wakes up at random). It runs as SYSTEM, so this needs the task to run
# elevated; a plain kill is restarted by Windows after 30 s, so the service is
# stopped first and any process left is killed. Started again when we are done.
# Start-now request: a file <Out>\start-now.flag (used once, then deleted)
# means the user asked for an immediate start. It waives the planned-time,
# user-idle and CPU-load checks; memory, power, turbo and "nothing else
# running" still apply. This lets the elevated scheduled task be run by hand.
$flag = Join-Path $Out "start-now.flag"
$forced = (-not $CheckOnly) -and (Test-Path $flag)
if ($forced) {
    Remove-Item $flag -Force
    Say "START-NOW requested by the user: planned-time, idle and CPU-load checks are reported but not enforced"
    $NotAfter = ""; $IdleMinutes = 0; $MaxCpuPercent = 101
}
$script:indexerStopped = $false
function Stop-Indexer {
    $procs = @(Get-Process SearchIndexer -ErrorAction SilentlyContinue)
    if ($procs.Count -eq 0) { Say "SearchIndexer not running"; return }
    Say ("SearchIndexer running (pid {0}, {1:n0} MB): stopping it" -f ($procs.Id -join ", "), (($procs | Measure-Object WorkingSet64 -Sum).Sum / 1MB))
    # Disabled while we run: otherwise the service's failure action (restart
    # after 30 s) or a trigger brings the indexer back. (Seen 2026-11-29: stop,
    # then kill, and it was running again within a minute.) Restored afterwards.
    try {
        $script:indexerStartMode = (Get-CimInstance Win32_Service -Filter "Name='WSearch'").StartMode
        Set-Service -Name WSearch -StartupType Disabled -ErrorAction Stop
        $script:indexerStopped = $true
        Stop-Service -Name WSearch -Force -ErrorAction Stop
    } catch { Say "  service disable/stop failed: $($_.Exception.Message)" }
    for ($w = 0; $w -lt 12 -and (Get-Process SearchIndexer -ErrorAction SilentlyContinue); $w++) { Start-Sleep -Seconds 5 }
    foreach ($q in @(Get-Process SearchIndexer -ErrorAction SilentlyContinue)) {
        try { Stop-Process -Id $q.Id -Force -ErrorAction Stop; Say "  killed pid $($q.Id)" }
        catch { Say "  kill of pid $($q.Id) failed: $($_.Exception.Message)" }
    }
    Start-Sleep -Seconds 3
    if (Get-Process SearchIndexer -ErrorAction SilentlyContinue) { Say "  SearchIndexer is STILL RUNNING (task not elevated?); continuing with the checks" }
    else { Say "  SearchIndexer is gone" }
}
function Restore-Indexer {
    if (-not $script:indexerStopped) { return }
    try {
        $mode = if ($script:indexerStartMode -eq "Manual") { "Manual" } else { "Automatic" }
        Set-Service -Name WSearch -StartupType $mode -ErrorAction Stop
        Start-Service -Name WSearch -ErrorAction Stop; Say "Windows Search service set back to $mode and started again"
    }
    catch { Say "could not start Windows Search again: $($_.Exception.Message)" }
}
if ($CheckOnly) {
    if (Get-Process SearchIndexer -ErrorAction SilentlyContinue) { Say "SearchIndexer is running (check only: left alone)" }
} else {
    Stop-Indexer
}

# lateness
if ($NotAfter -ne "") {
    $late = ((Get-Date) - [datetime]::Today.Add([timespan]::Parse($NotAfter))).TotalMinutes
    if ($late -gt $MaxLateMinutes -or $late -lt -5) { $reasons += "started {0:n0} min after the planned {1}" -f $late, $NotAfter }
}

# other benchmark activity
$javas = @(Get-Process java -ErrorAction SilentlyContinue)
if ($javas.Count -gt 0) { $reasons += "java already running (pid $($javas.Id -join ', '))" }
$lock = Join-Path $Out "running.txt"
if (Test-Path $lock) {
    foreach ($entry in Get-Content $lock) {
        $id = [int]$entry.Split("=")[1]
        if (Get-Process -Id $id -ErrorAction SilentlyContinue) { $reasons += "round lock is live ($entry)" }
    }
}
$jar = "target\occ-flink-0.1-SNAPSHOT-shaded.jar"
if (-not (Test-Path $jar)) { $reasons += "jar missing: $jar" }
if (-not (Test-Path (Join-Path $Out "streams"))) { $reasons += "streams missing: $Out\streams" }

# user activity
$lii = New-Object OccBench.Win+LASTINPUTINFO
$lii.cbSize = [uint32][Runtime.InteropServices.Marshal]::SizeOf($lii)
if ([OccBench.Win]::GetLastInputInfo([ref]$lii)) {
    $idleMin = ([OccBench.Win]::GetTickCount() - $lii.dwTime) / 60000.0
    Say ("user idle for {0:n1} min" -f $idleMin)
    if ($idleMin -lt $IdleMinutes) { $reasons += "keyboard/mouse used {0:n1} min ago (need {1} min idle)" -f $idleMin, $IdleMinutes }
} else {
    Say "user idle time not available (no interactive session); skipped"
}

# power
$power = [System.Windows.Forms.SystemInformation]::PowerStatus.PowerLineStatus
if ($power -ne "Online") { $reasons += "not on AC power ($power)" }
$throttle = (powercfg /query SCHEME_CURRENT SUB_PROCESSOR PROCTHROTTLEMAX | Select-String "Current AC Power Setting Index: 0x([0-9a-fA-F]+)")
if ($throttle) {
    $maxState = [Convert]::ToInt32($throttle.Matches[0].Groups[1].Value, 16)
    Say "power: $power, maximum processor state on AC: $maxState%"
    if ($maxState -ge 100) { $reasons += "turbo is on (maximum processor state $maxState%, protocol needs 99%)" }
} else {
    Say "power: $power, maximum processor state not readable; skipped"
}

# memory
$availGb = (Get-CimInstance Win32_PerfFormattedData_PerfOS_Memory).AvailableMBytes / 1024.0
Say ("memory available: {0:n1} GB" -f $availGb)
if ($availGb -lt $MinFreeGb) { $reasons += "only {0:n1} GB memory available (need {1})" -f $availGb, $MinFreeGb }

# CPU load, mean of 12 samples over one minute
$samples = @()
for ($i = 0; $i -lt 12; $i++) {
    $samples += [double](Get-CimInstance Win32_PerfFormattedData_PerfOS_Processor -Filter "Name='_Total'").PercentProcessorTime
    Start-Sleep -Seconds 5
}
$cpu = ($samples | Measure-Object -Average).Average
Say ("CPU load: mean {0:n1}% over 60 s (samples {1})" -f $cpu, ($samples -join " "))
if ($cpu -gt $MaxCpuPercent) { $reasons += "CPU busy: mean {0:n1}% (limit {1}%)" -f $cpu, $MaxCpuPercent }
$top = Get-Process | Sort-Object CPU -Descending | Select-Object -First 5 | ForEach-Object { $_.ProcessName }
Say "top processes by CPU time: $($top -join ', ')"

if ($reasons.Count -gt 0) {
    Say "NOT STARTED round ${Round}: $($reasons -join '; ')"
    Restore-Indexer
    exit 2
}
if ($CheckOnly) { Say "FREE: round $Round would start now (check only)"; exit 0 }

# run the round, keeping the system awake (ES_CONTINUOUS | ES_SYSTEM_REQUIRED)
$null = [OccBench.Win]::SetThreadExecutionState([uint32]"0x80000001")
$driverLog = Join-Path $Out "driver-round-$Round.log"
$driver = Join-Path $PSScriptRoot "run-matrix.ps1"
Say "START round $Round (driver log $driverLog, limit $MaxHours h)"
$p = Start-Process -FilePath "powershell.exe" -WorkingDirectory $root -WindowStyle Hidden -PassThru `
    -ArgumentList @("-NoProfile", "-ExecutionPolicy", "Bypass", "-File", "`"$driver`"", "-Round", $Round, "-Out", "`"$Out`"") `
    -RedirectStandardOutput $driverLog -RedirectStandardError (Join-Path $Out "driver-round-$Round.err.log")
$null = $p.Handle
if (-not $p.WaitForExit([int]($MaxHours * 3600 * 1000))) {
    Say "TIME LIMIT of $MaxHours h reached: stopping the round"
    & powershell.exe -NoProfile -ExecutionPolicy Bypass -File $driver -Stop -Out $Out | ForEach-Object { Say "  $_" }
    $code = "timeout"
} else {
    $code = $p.ExitCode
}
$null = [OccBench.Win]::SetThreadExecutionState([uint32]"0x80000000")
$done = @(Get-ChildItem -Path (Join-Path $Out "round-$Round") -Recurse -Filter "DONE" -ErrorAction SilentlyContinue).Count
Say "END round $Round exit=$code units_done=$done"
Restore-Indexer
