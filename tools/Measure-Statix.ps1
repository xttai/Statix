# Host diagnostic only. Read system counters, never capture screen contents.
[CmdletBinding()]
param([ValidateRange(1,1440)][int]$Minutes=60,
      [ValidateRange(5,300)][int]$IntervalSeconds=30,
      [string]$Adb='adb',
      [string]$OutFile=("Statix-"+(Get-Date -Format 'yyyyMMdd-HHmmss')+".txt"))
$ErrorActionPreference="Stop"
if(Test-Path -LiteralPath $OutFile){throw "Choose a new output name."}
$processId=(& $Adb shell pidof game.overlay | Select-Object -First 1)
if($processId -notmatch '^\d+$'){throw "Start Statix and connect one authorized device."}
$hz=[int](& $Adb shell getconf CLK_TCK)
if($hz -le 0){throw "Cannot read tick rate."}
"pid=$processId",$hz | Set-Content -Encoding UTF8 -LiteralPath $OutFile
$sample='p=$(pidof game.overlay); [ "$p" = "PID_VALUE" ] || exit 3; cat /proc/uptime; cat /proc/$p/stat | cut -d " " -f14,15,20; dumpsys meminfo game.overlay | grep -E "TOTAL PSS|Activities:|Views:|Graphics:|Code:|Heap:"; dumpsys window | grep -c "game.overlay.*APPLICATION_OVERLAY"; ps -T -p $p -o COMM | grep -c "Root monitor"; dumpsys power | grep -c "mWakefulness=Awake"; exit 0'
$sample=$sample.Replace('PID_VALUE',$processId)
$timer=[System.Diagnostics.Stopwatch]::StartNew()
do {
    $lines=@(& $Adb shell $sample)
    if ($LASTEXITCODE -ne 0 -or $lines.Count -lt 7) { throw "Process changed or device disconnected. Existing samples retained." }
    $lines | Add-Content -LiteralPath $OutFile -Encoding UTF8
    if($timer.Elapsed.TotalMinutes -ge $Minutes){break}
    Start-Sleep -Seconds $IntervalSeconds
} while ($true)
Write-Output "Saved $OutFile"
