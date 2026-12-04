# E1 main-table driver: one round of the scenario matrix, one JVM per approach,
# run one after another, pinned to the same cores. Resumable.
#
# Run from occ-flink/ after `mvn -o package`:
#   powershell -File tools/matrix/run-matrix.ps1 -Round 1          # a measured round (p = 4, 2 sources, max rate)
#   powershell -File tools/matrix/run-matrix.ps1 -Retention        # case-retention, p = 1, original source
#   powershell -File tools/matrix/run-matrix.ps1 -Stop             # stop the running round (JVM included)
#   powershell -File tools/matrix/run-matrix.ps1 -ExportStreams    # generate all streams once (gzip) into <Out>/streams
#
# Every round reads the streams from <Out>/streams (-Streams), so all rounds
# and approaches see identical data; a missing or changed stream stops the JVM.
# Export first; the export verifies (and keeps) streams already there.
#
# Checkpointing: each (round, approach) is one unit in
# <Out>/round-<n>/<NN>-<approach>/. A unit that finishes with exit 0 and a CSV
# gets a DONE file; rerunning the same command skips DONE units and reruns
# the others from scratch (a stopped or failed approach loses only its own
# few minutes). progress.log in <Out> has one line per unit.
#
# Rounds are interleaved: each round runs every approach once, in an order
# shuffled with the round number as seed (the same order when resumed).
param(
    [int]$Round = 0,
    [switch]$Retention,
    [switch]$Stop,
    [switch]$ExportStreams,
    [string]$Streams = "",          # default <Out>\streams
    [string]$Out = "results\e1",
    [int]$Parallelism = 4,
    [int]$Sources = 2,
    [string]$Rate = "max",
    [int]$Reps = 2,
    [int]$Cases = 5000,           # cases per matrix point (the scale scenario keeps its own sizes)
    [string]$Heap = "12g",
    [long]$Affinity = 0x3FC,
    [int]$Cpus = 8,
    [string]$Scenarios = "deviation-rate,deviation-share,out-of-order,warm-start,deviation-type,concurrency,loops,trace-length,log-coverage,scale,real-models",
    [string]$ExcludePoints = "BPI2015R2014_IMf0.2",
    [string]$Algorithms = "IWS,C-3PA,Zaman(10),Zaman-cases,Zaman-imp,OSC,BttO(NONE),BttO(NGRAMS),vanZelst,OCTS,PMOC-lang,PMOC(Sec6),MP-Declare,Mobucon,HMMConf,VIOLA"
)
$ErrorActionPreference = "Stop"
New-Item -ItemType Directory -Force $Out | Out-Null
$lock = Join-Path $Out "running.txt"
$progress = Join-Path $Out "progress.log"

# A process from the lock file, only if it is still the one we started (after a
# reboot the id may belong to an unrelated process: never touch that one).
function Get-LiveProcess([string]$entry) {
    $parts = $entry.Split("=")
    $expected = if ($parts[0] -eq "jvm") { "java" } else { "powershell" }
    try { $p = Get-Process -Id ([int]$parts[1]) -ErrorAction Stop } catch { return $null }
    if ($p.ProcessName -ne $expected) { return $null }
    return $p
}

# Appends a line to progress.log; a reader holding the file (an editor, a
# tail) must never stop the round, so retry briefly and then give up quietly.
function Write-ProgressLine([string]$line) {
    for ($try = 0; $try -lt 20; $try++) {
        try { Add-Content -Encoding utf8 -Path $progress -Value $line -ErrorAction Stop; return }
        catch { Start-Sleep -Milliseconds 500 }
    }
    Write-Output "(progress.log busy, line not written: $line)"
}

if ($Stop) {
    if (-not (Test-Path $lock)) { Write-Output "nothing running"; exit 0 }
    foreach ($line in Get-Content $lock) {
        $p = Get-LiveProcess $line
        if ($p) { Stop-Process -Id $p.Id -Force; Write-Output "stopped $line" }
    }
    Remove-Item $lock -Force
    Write-ProgressLine ("{0} STOPPED by user" -f (Get-Date -Format "yyyy-MM-dd HH:mm:ss"))
    exit 0
}

if ($Streams -eq "") { $Streams = Join-Path $Out "streams" }

if ($ExportStreams) {
    $jar = (Resolve-Path "target\occ-flink-0.1-SNAPSHOT-shaded.jar").Path
    $java = "C:\Program Files\Java\jdk-11\bin\java.exe"
    foreach ($set in @(@{ s = $Scenarios; c = $Cases }, @{ s = "case-retention"; c = 0 })) {
        $a = @("-Xmx$Heap", "-cp", $jar, "org.occflink.bench.scenario.ScenarioRunner", "--scenarios=$($set.s)",
            "--exclude-points=$ExcludePoints", "--export-streams=$Streams")
        if ($set.c -gt 0) { $a += "--cases=$($set.c)" }
        & $java @a
        if ($LASTEXITCODE -ne 0) { Write-Output "stream export failed"; exit 1 }
    }
    Write-ProgressLine ("{0} streams exported to {1}" -f (Get-Date -Format "yyyy-MM-dd HH:mm:ss"), $Streams)
    exit 0
}

if ($Retention) {
    $roundName = "round-retention"
    $Scenarios = "case-retention"
    $Parallelism = 1
    $Sources = 0                  # original single source: capped runs stay deterministic
    $Cases = 0                    # caps are defined against the base stream (1,000 cases, 100 open)
    $Seed = 1000
} elseif ($Round -ge 1) {
    $roundName = "round-$Round"
    $Seed = $Round
} else {
    throw "give -Round <n> (1, 2, 3, ...), -Retention or -Stop"
}

# one driver at a time
if (Test-Path $lock) {
    foreach ($line in Get-Content $lock) {
        if (Get-LiveProcess $line) { throw "a round is already running ($lock); use -Stop first" }
    }
}
Set-Content -Encoding ascii $lock "driver=$PID"

$java = "C:\Program Files\Java\jdk-11\bin\java.exe"
$jar = "target\occ-flink-0.1-SNAPSHOT-shaded.jar"
$roundDir = Join-Path $Out $roundName
New-Item -ItemType Directory -Force $roundDir | Out-Null

$names = $Algorithms.Split(",")
$order = $names | Get-Random -Count $names.Count -SetSeed $Seed
Write-Output ("{0}: {1} approaches, order: {2}" -f $roundName, $names.Count, ($order -join ", "))

$i = 0
foreach ($alg in $order) {
    $i++
    $safe = $alg -replace '[^A-Za-z0-9-]', '_'
    $dir = Join-Path $roundDir ("{0:d2}-{1}" -f $i, $safe)
    if (Test-Path (Join-Path $dir "DONE")) { Write-Output "skip $alg (done)"; continue }
    if (Test-Path $dir) { Remove-Item -Recurse -Force $dir }
    New-Item -ItemType Directory -Force $dir | Out-Null

    $jvmArgs = @("-Xms$Heap", "-Xmx$Heap", "-XX:ActiveProcessorCount=$Cpus", "-XX:ParallelGCThreads=2",
        "-XX:ConcGCThreads=1", "-XX:CICompilerCount=2", "-cp", $jar,
        "org.occflink.bench.scenario.ScenarioRunner", "--scenarios=$Scenarios", "--exclude-points=$ExcludePoints",
        "`"--algorithms=$alg`"", "--reps=$Reps", "--parallelism=$Parallelism", "--out=$dir", "--streams=$Streams")
    if ($Sources -gt 0) { $jvmArgs += @("--sources=$Sources", "--rate=$Rate") }
    if ($Cases -gt 0) { $jvmArgs += "--cases=$Cases" }

    $start = Get-Date
    $p = Start-Process -FilePath $java -ArgumentList $jvmArgs -NoNewWindow -PassThru `
        -RedirectStandardOutput (Join-Path $dir "run.log") -RedirectStandardError (Join-Path $dir "err.log")
    $null = $p.Handle            # keep the handle so ExitCode is available after exit
    $p.ProcessorAffinity = [IntPtr]$Affinity
    Set-Content -Encoding ascii $lock @("driver=$PID", "jvm=$($p.Id)")
    $p.WaitForExit()
    $mins = [math]::Round(((Get-Date) - $start).TotalMinutes, 1)
    $csv = Get-ChildItem -Path $dir -Filter "matrix-*.csv" -ErrorAction SilentlyContinue
    if ($p.ExitCode -eq 0 -and $csv) {
        Set-Content -Encoding ascii (Join-Path $dir "DONE") ("{0} {1} min" -f (Get-Date -Format "yyyy-MM-dd HH:mm:ss"), $mins)
        $status = "DONE"
    } else {
        $status = "FAILED exit $($p.ExitCode)"
    }
    $msg = "{0} {1} {2} {3} after {4} min" -f (Get-Date -Format "yyyy-MM-dd HH:mm:ss"), $roundName, $alg, $status, $mins
    Write-ProgressLine $msg
    Write-Output $msg
}
Set-Content -Encoding ascii $lock "driver=$PID"

$done = @(Get-ChildItem -Path $roundDir -Recurse -Filter "DONE").Count
$msg = "{0} {1} finished: {2}/{3} approaches done" -f (Get-Date -Format "yyyy-MM-dd HH:mm:ss"), $roundName, $done, $names.Count
Write-ProgressLine $msg
Write-Output $msg
Remove-Item $lock -Force
