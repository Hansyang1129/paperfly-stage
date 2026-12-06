#Requires -Version 5.1
<#
.SYNOPSIS
    Activates PaperFly Workbench over USB ADB on Windows.
.NOTES
    Requires adb.exe. Place adb.exe in the same folder as this script,
    or add its directory to PATH. adb is NOT bundled with this repository.
    Verified on Huawei MatePad 11 running HarmonyOS 4.2.
#>
[CmdletBinding()]
param(
    [Parameter(Position = 0)]
    [string]$Serial
)

# IMPORTANT: use 'Continue' so that adb's stderr (e.g. "Activity not started,
# its current task has been brought to the front") does NOT become a terminating
# NativeCommandError under PowerShell 5.1.
$ErrorActionPreference = 'Continue'
$exitCode = 0

try {
    # ---------- 1. Locate adb.exe ----------
    $adbBin = $null
    $probe  = @()

    $scriptDir = $PSScriptRoot
    if (-not $scriptDir) { $scriptDir = (Get-Location).Path }
    if ($scriptDir) { $probe += (Join-Path $scriptDir 'adb.exe') }

    $cwd = (Get-Location).Path
    if ($cwd -and ($cwd -ne $scriptDir)) { $probe += (Join-Path $cwd 'adb.exe') }

    if ($env:ANDROID_HOME)     { $probe += (Join-Path $env:ANDROID_HOME     'platform-tools\adb.exe') }
    if ($env:ANDROID_SDK_ROOT) { $probe += (Join-Path $env:ANDROID_SDK_ROOT 'platform-tools\adb.exe') }
    if ($env:LOCALAPPDATA)     { $probe += (Join-Path $env:LOCALAPPDATA     'Android\Sdk\platform-tools\adb.exe') }

    foreach ($p in $probe) {
        if ($p -and (Test-Path -LiteralPath $p -PathType Leaf)) { $adbBin = $p; break }
    }
    if (-not $adbBin) {
        $c = Get-Command adb.exe -ErrorAction SilentlyContinue
        if ($c) { $adbBin = $c.Source }
    }
    if (-not $adbBin) {
        $searched = ($probe | Where-Object { $_ }) -join "`r`n  "
        throw ("adb.exe not found. adb is NOT bundled with this repo; please provide your own.`r`nSearched:`r`n  " + $searched + "`r`n  PATH`r`nPlace adb.exe in the same folder as this script, or add its directory to PATH.")
    }
    Write-Host "Using adb: $adbBin"

    # ---------- 2. Pick a device ----------
    $devicesRaw = @(& $adbBin devices 2>&1 | ForEach-Object { "$_" })
    $connected  = @()
    foreach ($line in $devicesRaw) {
        if ($line -match '^(\S+)\s+device\s*$') { $connected += $Matches[1] }
    }

    if ($Serial) {
        if (-not ($connected -contains $Serial)) {
            throw "Device not connected or not authorized: $Serial"
        }
    }
    elseif ($connected.Count -eq 1) {
        $Serial = $connected[0]
    }
    elseif ($connected.Count -gt 1) {
        $withApp = @()
        foreach ($c in $connected) {
            $pmOut = @(& $adbBin -s $c shell pm path cn.paperfly.workbench 2>&1 | ForEach-Object { "$_" })
            if ($pmOut -match '^package:') { $withApp += $c }
        }
        if ($withApp.Count -eq 1) {
            $Serial = $withApp[0]
        }
        else {
            throw ("Multiple devices connected. Pass the target serial as the first argument.`r`nConnected:`r`n" + ($connected -join "`r`n"))
        }
    }
    else {
        throw ("No authorized device. Connect USB, unlock the device, and allow USB debugging.`r`n" + ($devicesRaw -join "`r`n"))
    }

    # ---------- 3. Launch the app (tolerate "already in front") ----------
    Write-Host "Activating OpenWorkbench on device $Serial ..."
    $amOut  = @(& $adbBin -s $Serial shell am start -n cn.paperfly.workbench/.MainActivity 2>&1 | ForEach-Object { "$_" })
    $amExit = $LASTEXITCODE
    if ($amExit -ne 0) {
        $joined = $amOut -join "`n"
        if ($joined -match 'brought to the front|already running|Activity not started') {
            Write-Host "App is already in the foreground, continuing."
        }
        else {
            throw "Failed to launch app (adb exit $amExit): $joined"
        }
    }
    Start-Sleep -Seconds 1

    # ---------- 4. Push and run activation script on device ----------
    # Uses `cut -d: -f2` (verified working on HarmonyOS 4.2), not `sed`.
    $activateSh = @'
APK=$(pm path cn.paperfly.workbench | cut -d: -f2 | head -n 1)
[ -n "$APK" ] || { echo 'OpenWorkbench is not installed'; exit 1; }
if SCRIPT=$(unzip -p "$APK" assets/activate.sh 2>/dev/null) && [ -n "$SCRIPT" ]; then
  printf '%s\n' "$SCRIPT" | sh
else
  sh /sdcard/Android/data/cn.paperfly.workbench/files/activate.sh
fi
'@
    # Normalize CRLF -> LF so remote sh does not see stray \r
    $activateSh = $activateSh -replace "`r`n", "`n"

    $tmp = Join-Path $env:TEMP ("paperfly-activate-{0}.sh" -f [guid]::NewGuid().ToString('N'))
    $utf8NoBom = New-Object System.Text.UTF8Encoding($false)
    [System.IO.File]::WriteAllText($tmp, $activateSh, $utf8NoBom)

    try {
        $pushOut  = @(& $adbBin -s $Serial push $tmp /data/local/tmp/paperfly-activate.sh 2>&1 | ForEach-Object { "$_" })
        $pushExit = $LASTEXITCODE
        if ($pushExit -ne 0) {
            throw ("adb push failed (exit $pushExit):`r`n" + ($pushOut -join "`r`n"))
        }

        $shOut  = @(& $adbBin -s $Serial shell sh /data/local/tmp/paperfly-activate.sh 2>&1 | ForEach-Object { "$_" })
        $shExit = $LASTEXITCODE
        if ($shOut.Count -gt 0) { Write-Host ($shOut -join "`r`n") }
        if ($shExit -ne 0) {
            throw "Activation script failed (exit $shExit)"
        }
    }
    finally {
        # Clean up the temporary script on the device, regardless of success/failure.
        if ($adbBin -and $Serial) {
            & $adbBin -s $Serial shell rm -f /data/local/tmp/paperfly-activate.sh 2>&1 | Out-Null
        }
        Remove-Item -LiteralPath $tmp -Force -ErrorAction SilentlyContinue
    }

    # ---------- 5. Poll log to confirm attachment ----------
    $logPath   = '/data/local/tmp/paperfly-workbench-server.log'
    $activated = $false
    for ($i = 1; $i -le 15; $i++) {
        $log = @(& $adbBin -s $Serial shell cat $logPath 2>&1 | ForEach-Object { "$_" })
        if (($log -join "`n") -match 'Attached to app process|Another workbench helper is already attached') {
            $activated = $true
            break
        }
        Start-Sleep -Seconds 1
    }

    if ($activated) {
        Write-Host 'Activated. After the tablet shows "Activated", you can unplug USB.'
        Write-Host 'Re-run this file after reboot or APK update.'
    }
    else {
        & $adbBin -s $Serial shell cat $logPath 2>&1 | ForEach-Object { "$_" } | Write-Host
        Write-Host 'Not confirmed attached to App. Keep tablet unlocked and re-run.'
        $exitCode = 1
    }
}
catch {
    Write-Host ("[ERROR] " + $_.Exception.Message) -ForegroundColor Red
    $exitCode = 1
}
finally {
    if ($exitCode -ne 0) {
        Write-Host 'Activation incomplete. Check USB debugging authorization and the error above.' -ForegroundColor Yellow
    }
}

exit $exitCode