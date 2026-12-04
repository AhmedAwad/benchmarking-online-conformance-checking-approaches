# Scaling study driver: one JVM per approach, one after another, each pinned
# to the same set of cores with fixed JVM settings (ScalingRunner does the
# warm-up, measured runs and invariance check inside the JVM).
#
# Run from occ-flink/ after `mvn -o package`:
#   powershell -File tools/scaling/run-scaling.ps1 [-Model mixed] [-Cases 5000] [-Ps 1,2,4] [-Affinity 0x3FC]
#     [-Sources 2] [-Rate max|20000|0.5xcap] [-BufferTimeoutMs n]
# Source tasks share the pinned cores with the checker workers: keep
# Sources + max(Ps) within -Cpus.
#
# Default affinity 0x3FC = logical processors 2-9: the 8 E-cores of the
# Core Ultra 7 165U (one shared L3; the P-cores 0-1/10-11 and the low-power
# E-cores 12-13 stay out). Read the core types with GetSystemCpuSetInformation
# (EfficiencyClass) before using another machine.
param(
    [string]$Model = "mixed",
    [int]$Cases = 5000,
    [string]$Ps = "1,2,4",
    [long]$Affinity = 0x3FC,
    [int]$Cpus = 8,
    [string]$Heap = "6g",
    [int]$Sources = 0,          # 0: original single source; k: k partitioned sources (SourceSpec)
    [string]$Rate = "",         # max | <events/s> | <f>xcap (needs -Sources)
    [int]$BufferTimeoutMs = -1,
    [string]$Algorithms = "NoOp,IWS,C-3PA,Zaman(10),Zaman-cases,Zaman-imp,OSC,BttO(NONE),BttO(NGRAMS),vanZelst,OCTS,PMOC-lang,PMOC(Sec6),MP-Declare,Mobucon,HMMConf,VIOLA"
)
$ErrorActionPreference = "Stop"
$java = "C:\Program Files\Java\jdk-11\bin\java.exe"
$jar = "target\occ-flink-0.1-SNAPSHOT-shaded.jar"
$stamp = Get-Date -Format "yyyyMMdd-HHmmss"
$out = "results\scaling-$Model-$stamp"
New-Item -ItemType Directory -Force $out | Out-Null
Write-Output "output: $out"

$i = 0
foreach ($alg in $Algorithms.Split(",")) {
    $i++
    $safe = $alg -replace '[^A-Za-z0-9-]', '_'
    $dir = Join-Path $out ("{0:d2}-{1}" -f $i, $safe)   # numbered: an approach may be listed more than once (repeated JVM starts)
    New-Item -ItemType Directory -Force $dir | Out-Null
    $jvmArgs = @("-Xms$Heap", "-Xmx$Heap", "-XX:ActiveProcessorCount=$Cpus", "-XX:ParallelGCThreads=2",
        "-XX:ConcGCThreads=1", "-XX:CICompilerCount=2", "-cp", $jar,
        "org.occflink.bench.scenario.ScalingRunner", "--model=$Model", "--cases=$Cases", "--ps=$Ps",
        "`"--algorithms=$alg`"", "--out=$dir")
    if ($Sources -gt 0) { $jvmArgs += "--sources=$Sources" }
    if ($Rate) { $jvmArgs += "--rate=$Rate" }
    if ($BufferTimeoutMs -ge 0) { $jvmArgs += "--bufferTimeoutMs=$BufferTimeoutMs" }
    $start = Get-Date
    $p = Start-Process -FilePath $java -ArgumentList $jvmArgs -NoNewWindow -PassThru `
        -RedirectStandardOutput (Join-Path $dir "run.log") -RedirectStandardError (Join-Path $dir "err.log")
    $p.ProcessorAffinity = [IntPtr]$Affinity
    $p.WaitForExit()
    $mins = [math]::Round(((Get-Date) - $start).TotalMinutes, 1)
    Write-Output ("DONE {0} exit {1} after {2} min" -f $alg, $p.ExitCode, $mins)
}

# one CSV for the study
$csvs = Get-ChildItem -Path $out -Recurse -Filter "scaling-*.csv"
if ($csvs) {
    $merged = Join-Path $out "scaling.csv"
    Get-Content $csvs[0].FullName -TotalCount 1 | Set-Content -Encoding utf8 $merged
    foreach ($c in $csvs) { Get-Content $c.FullName | Select-Object -Skip 1 | Add-Content -Encoding utf8 $merged }
    Write-Output "merged: $merged"
}
Write-Output "ALL DONE"
