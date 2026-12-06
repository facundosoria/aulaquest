# AulaQuest practical IDE launcher for Windows PowerShell 5.1 and PowerShell 7.
# When this computer does not have the IDE yet, or the course published a new version, it first runs the
# same checks and download as the installer. Then it starts the IDE in a hidden docker process, so this
# window is free as soon as the IDE is up. It never closes your window.
& {
    $ErrorActionPreference = 'Continue'
    # The restore logic is written once: the launcher dot-sources this text and the hidden watcher of the app
    # gets the same text, so the rules cannot drift apart.
    $restoreText = @'
function Say([string]$text, [string]$color) { Write-Host $text -ForegroundColor $color }
$wslMarker = '# Managed by TPI Assessment while the app runs; your own file is restored when it closes.'

function Get-Sha256Text([string]$text) {
    # SHA-256 of the text, lower case hexadecimal: it tells whether the managed file is still ours.
    $sha = [System.Security.Cryptography.SHA256]::Create()
    try {
        $hash = $sha.ComputeHash((New-Object System.Text.UTF8Encoding($false)).GetBytes($text))
        return ([System.BitConverter]::ToString($hash) -replace '-', '').ToLowerInvariant()
    } finally {
        $sha.Dispose()
    }
}

function Invoke-WslReclaim() {
    # Gives the page cache of the Docker VM back to Windows, always and without a threshold: the cache only grows
    # while the app compiles, and WSL returns it to Windows only when the VM is idle. The app downloads its heavy
    # toolchains after this launch, so a threshold left ~2 GB cached just below it; dropping every 60 s did not
    # slow the builds down.
    # Every failure is silent: a missing or broken wsl never stops the launch or the watcher.
    try {
        $wslTool = Get-Command wsl -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
        if (-not $wslTool) { return }
        $vmScript = 'sync; echo 1 > /proc/sys/vm/drop_caches; echo 1 > /proc/sys/vm/compact_memory'
        # --exec runs sh without a login shell in between, so the script reaches the VM as one argument.
        $reclaim = Start-Process -FilePath $wslTool.Source -ArgumentList ('-d docker-desktop --exec sh -c "' + $vmScript + '"') -WindowStyle Hidden -PassThru -ErrorAction Stop
        if (-not $reclaim.WaitForExit(30000)) {
            try { $reclaim.Kill() } catch { }
        }
    } catch {
        return
    }
}

function Get-DockerClientCommand() {
    # The docker client the launcher resolved (it may live outside the PATH), else the one on the PATH.
    if ($dockerClient) { return $dockerClient }
    return 'docker'
}

function Test-AppRunning() {
    # True when the app container exists and the daemon answers. A silent daemon counts as "not running".
    $existing = $null
    try {
        $existing = & (Get-DockerClientCommand) ps -a --filter 'name=^/tpi-desktop$' --format '{{.Names}}' 2>$null
    } catch {
        return $false
    }
    if ($LASTEXITCODE -ne 0) { return $false }
    return [bool]$existing
}

function Restore-WslOriginal([string]$launchId, [bool]$isRecovery, [bool]$ignoreApp = $false) {
    # Puts the student's own settings back once the app is not running. Every failure is one short line.
    # Gives $false when the file stopped being ours (the student edited it): the launch must leave it alone.
    # $ignoreApp: the running app is not the one of this launch, so no watcher of this launch will restore.
    try {
        if (-not $wslPath) { return $true }
        $statePath = "$wslPath.tpi-state"
        $originalPath = "$wslPath.tpi-original"
        if (-not (Test-Path -LiteralPath $statePath -PathType Leaf)) { return $true }
        $state = @{}
        foreach ($line in [System.IO.File]::ReadAllLines($statePath)) {
            $at = $line.IndexOf('=')
            if ($at -gt 0) { $state[$line.Substring(0, $at)] = $line.Substring($at + 1) }
        }
        if (-not $isRecovery -and ("$($state['launch'])" -ne "$launchId")) { return $true }
        if (-not $ignoreApp -and (Test-AppRunning)) { return $true }
        $owned = $false
        if (Test-Path -LiteralPath $wslPath -PathType Leaf) {
            $current = [System.IO.File]::ReadAllText($wslPath)
            if ($current.Contains($wslMarker) -and (Get-Sha256Text $current) -eq "$($state['written'])") {
                $owned = $true
            }
        }
        if (-not $owned) {
            # The current file is not the managed text this launch wrote: it is the student's file now.
            if (Test-Path -LiteralPath $wslPath -PathType Leaf) {
                $current = [System.IO.File]::ReadAllText($wslPath)
                if ($current.Contains($wslMarker)) {
                    # The student edited the managed file: their edit stays and the original copy is kept aside.
                    Remove-Item -LiteralPath "$originalPath.old" -Force -ErrorAction SilentlyContinue
                    if (Test-Path -LiteralPath $originalPath -PathType Leaf) {
                        [System.IO.File]::Move($originalPath, "$originalPath.old")
                    }
                    Remove-Item -LiteralPath $statePath -Force -ErrorAction SilentlyContinue
                    return $false
                }
            }
            # No marker: the managed file was never written (a crash before the replace) or the student
            # replaced it. Their file stays, and the copy of the original is a duplicate of it.
            Remove-Item -LiteralPath $originalPath -Force -ErrorAction SilentlyContinue
            Remove-Item -LiteralPath $statePath -Force -ErrorAction SilentlyContinue
            return $true
        }
        # Only an explicit original=absent deletes the file; a corrupt state never loses the student's settings.
        if ("$($state['original'])" -eq 'absent') {
            Remove-Item -LiteralPath $wslPath -Force -ErrorAction SilentlyContinue
        } elseif (Test-Path -LiteralPath $originalPath -PathType Leaf) {
            [System.IO.File]::Copy($originalPath, $wslPath, $true)
        }
        Remove-Item -LiteralPath $originalPath -Force -ErrorAction SilentlyContinue
        Remove-Item -LiteralPath $statePath -Force -ErrorAction SilentlyContinue
        return $true
    } catch {
        Say ('[!] ' + @@M_W08_TEXT@@ + ' (APP-W08)') 'Yellow'
        return $true
    }
}
'@
    . ([scriptblock]::Create($restoreText))
    # The hidden watcher of the app gets the same restore text, plus a head and a tail of its own.
    $watchHead = @'
param($clientPid, $launchId, $wslPath, $dockerClient)
$ErrorActionPreference = 'Continue'
$launchDir = Join-Path ([System.IO.Path]::GetTempPath()) 'tpi-desktop-launch'
$startedPath = Join-Path $launchDir ('wsl-restore-' + $launchId + '.started')
try { [System.IO.File]::WriteAllText($startedPath, '') } catch { }
'@
    $watchTail = @'
$endsAt = (Get-Date).AddHours(24)
# While the app is open its VM cache is given back every TPI_RECLAIM_SECONDS (default 60).
$reclaimSeconds = 60
if ($env:TPI_RECLAIM_SECONDS) { $reclaimSeconds = [int]$env:TPI_RECLAIM_SECONDS }
while (Get-Process -Id $clientPid -ErrorAction SilentlyContinue) {
    try { Wait-Process -Id $clientPid -Timeout $reclaimSeconds -ErrorAction SilentlyContinue } catch { }
    if ((Get-Date) -ge $endsAt) { break }
    if (Get-Process -Id $clientPid -ErrorAction SilentlyContinue) { Invoke-WslReclaim }
}
while ($true) {
    $running = $null
    $daemonUp = $true
    try {
        $running = & (Get-DockerClientCommand) ps -a --filter 'name=^/tpi-desktop$' --format '{{.Names}}' 2>$null
    } catch {
        $daemonUp = $false
    }
    if ($LASTEXITCODE -ne 0) { $daemonUp = $false }
    if (-not $daemonUp) { break }
    if (-not $running) { break }
    if ((Get-Date) -ge $endsAt) { break }
    Start-Sleep -Seconds 5
}
Restore-WslOriginal $launchId $false
# One last reclaim once the app is gone: the cache of the session would otherwise stay in the VM of Docker
# Desktop, which keeps running. Only while Docker answers: with Docker stopped, calling wsl would boot the VM again.
if ($daemonUp) { Invoke-WslReclaim }
Remove-Item -LiteralPath (Join-Path $launchDir ('wsl-restore-' + $launchId + '.ps1')), $startedPath -Force -ErrorAction SilentlyContinue
'@
    function Get-WslCeilingMb() {
        # The memory ceiling of the WSL VM, in MB: min(6 GiB, RAM - 2 GiB), never below 2 GiB. It is only a safety
        # net: the VM uses what it needs and its cache is given back while the app runs.
        # TPI_TEST_TOTAL_RAM_BYTES replaces the RAM of this machine (tests). An unreadable RAM gives 6 GiB.
        $gib = [int64]1073741824
        $total = [int64]0
        if ($env:TPI_TEST_TOTAL_RAM_BYTES) {
            $total = [int64]$env:TPI_TEST_TOTAL_RAM_BYTES
        } else {
            try {
                $total = [int64](Get-CimInstance -ClassName Win32_ComputerSystem -ErrorAction Stop).TotalPhysicalMemory
            } catch {
                $total = [int64]0
            }
        }
        $ceiling = 6 * $gib
        if ($total -gt 0 -and ($total - 2 * $gib) -lt $ceiling) { $ceiling = $total - 2 * $gib }
        if ($ceiling -lt 2 * $gib) { $ceiling = 2 * $gib }
        return [int64][math]::Floor($ceiling / 1048576)
    }
    function Set-WslStandard([string]$text) {
        # Gives the managed text: the marker first, the three values of the course, every other line kept.
        $nl = "`r`n"
        if ($text -and $text -notmatch "`r`n") { $nl = "`n" }
        $lines = New-Object System.Collections.Generic.List[string]
        if ($text) {
            foreach ($line in ($text -split "`r?`n")) { $lines.Add($line) }
            if ($lines[$lines.Count - 1] -eq '') { $lines.RemoveAt($lines.Count - 1) }
        }
        for ($i = $lines.Count - 1; $i -ge 0; $i--) {
            if ($lines[$i].Trim() -eq $wslMarker) { $lines.RemoveAt($i) }
        }
        $wanted = @(
            @('wsl2', 'memory', ([string]$wslCeilingMb + 'MB')),
            @('wsl2', 'swap', '2GB'),
            @('experimental', 'autoMemoryReclaim', 'dropCache')
        )
        foreach ($item in $wanted) {
            $section = $item[0]
            $key = $item[1]
            $current = ''
            $sectionEnd = -1
            $inFirst = $false
            $seen = $false
            $found = New-Object System.Collections.Generic.List[int]
            for ($i = 0; $i -lt $lines.Count; $i++) {
                $line = $lines[$i]
                if ($line -match '^\s*\[([^\]]+)\]\s*$') {
                    $current = $Matches[1].Trim().ToLowerInvariant()
                    $inFirst = ($current -eq $section -and -not $seen)
                    if ($inFirst) {
                        $seen = $true
                        $sectionEnd = $i
                    }
                    continue
                }
                if ($current -ne $section) { continue }
                if ($inFirst -and $line.Trim() -ne '') { $sectionEnd = $i }
                if ($line -match ('^\s*' + $key + '\s*=')) { $found.Add($i) }
            }
            foreach ($at in $found) {
                $indent = ''
                if ($lines[$at] -match '^(\s*)') { $indent = $Matches[1] }
                $lines[$at] = $indent + $key + '=' + $item[2]
            }
            if ($found.Count -gt 0) { continue }
            $entry = $key + '=' + $item[2]
            if ($sectionEnd -ge 0) {
                $lines.Insert($sectionEnd + 1, $entry)
            } else {
                if ($lines.Count -gt 0 -and $lines[$lines.Count - 1].Trim() -ne '') { $lines.Add('') }
                $lines.Add('[' + $section + ']')
                $lines.Add($entry)
            }
        }
        $lines.Insert(0, $wslMarker)
        return ($lines -join $nl) + $nl
    }
    # The text the previous version of this script wrote into a missing file: nothing of the student was in it.
    $legacyBuilt = "[wsl2]`r`nmemory=8GB`r`nswap=4GB`r`n`r`n[experimental]`r`nautoMemoryReclaim=gradual`r`n"
    function Remove-WslMarkerText([string]$text) {
        # The same file without the marker line of this script: what the student keeps when ours cannot be undone.
        $nl = "`r`n"
        if ($text -notmatch "`r`n") { $nl = "`n" }
        $kept = New-Object System.Collections.Generic.List[string]
        foreach ($line in ($text -split "`r?`n")) {
            if ($line.Trim() -ne $wslMarker) { $kept.Add($line) }
        }
        while ($kept.Count -gt 0 -and $kept[$kept.Count - 1].Trim() -eq '') { $kept.RemoveAt($kept.Count - 1) }
        return (($kept -join $nl) + $nl)
    }
    function Save-WslOriginal([string]$managedText) {
        # Keeps the student's own file, or its absence, once per launch and before the first write of this launch.
        $statePath = "$wslPath.tpi-state"
        $originalPath = "$wslPath.tpi-original"
        $backupPath = "$wslPath.tpi-backup"
        if (Test-Path -LiteralPath $statePath -PathType Leaf) { return }
        $exists = Test-Path -LiteralPath $wslPath -PathType Leaf
        $text = ''
        if ($exists) { $text = [System.IO.File]::ReadAllText($wslPath) }
        $original = 'absent'
        if ($exists -and $text.Contains($wslMarker)) {
            # A managed file with no state (an interrupted restore, or a cleanup tool removed the .tpi files).
            # It is never deleted: the copy of the original is used when it survived, and otherwise the file
            # comes back as the student's own, without the marker line of this script.
            $original = 'present'
            if (-not (Test-Path -LiteralPath $originalPath -PathType Leaf)) {
                [System.IO.File]::WriteAllText($originalPath, (Remove-WslMarkerText $text),
                    (New-Object System.Text.UTF8Encoding($false)))
            }
        } elseif ($exists) {
            if (Test-Path -LiteralPath $backupPath -PathType Leaf) {
                # The previous version of this script copied the student's file here: that copy is the original.
                $original = 'present'
                [System.IO.File]::Copy($backupPath, $originalPath, $true)
                Remove-Item -LiteralPath $backupPath -Force -ErrorAction SilentlyContinue
            } elseif ($text -eq $legacyBuilt) {
                # That file came from this script, not from the student.
                $original = 'absent'
            } else {
                $original = 'present'
                [System.IO.File]::Copy($wslPath, $originalPath, $true)
            }
        }
        $stateText = 'original=' + $original + "`n" + 'launch=' + $launchId + "`n"
        $stateText = $stateText + 'written=' + (Get-Sha256Text $managedText) + "`n"
        [System.IO.File]::WriteAllText($statePath, $stateText, (New-Object System.Text.UTF8Encoding($false)))
    }
    function Undo-WslStandard() {
        # The launch stops without a running app: the student's own settings go back before the script ends.
        if ($wslWritten) { $null = Restore-WslOriginal $launchId $false }
    }
    function Wait-Daemon() {
        # Waits for the daemon of Docker Desktop, at most TPI_DAEMON_WAIT_SECONDS (default 180), every 2 s.
        $seconds = 180
        if ($env:TPI_DAEMON_WAIT_SECONDS) { $seconds = [int]$env:TPI_DAEMON_WAIT_SECONDS }
        $endsAt = (Get-Date).AddSeconds($seconds)
        while ($true) {
            & $dockerCommand info *> $null
            if ($LASTEXITCODE -eq 0) { return $true }
            if ((Get-Date) -ge $endsAt) { return $false }
            Start-Sleep -Seconds 2
        }
    }
    function Test-WslStandard([int64]$bytes) {
        # 'applied', 'usable', 'over', 'too-small' or 'unknown'. Applied is the band [ceiling x 0.93, ceiling]
        # (Docker reports a little less than the VM has). Usable is a smaller VM of at least 2 GiB (the student's
        # own settings): the app runs there, so no restart is offered. Over and too-small offer the restart.
        if ($bytes -lt 0) { return 'unknown' }
        $ceilingBytes = $wslCeilingMb * 1048576
        if ($bytes -le $ceilingBytes -and $bytes -ge [int64][math]::Floor($ceilingBytes * 0.93)) { return 'applied' }
        if ($bytes -gt $ceilingBytes) { return 'over' }
        if ($bytes -ge 2147483648) { return 'usable' }
        return 'too-small'
    }
    function Get-DockerRoots() {
        # The folders that may hold Docker Desktop: the machine-wide one and the per-user one.
        # TPI_DOCKER_SEARCH_ROOTS (separated by ;) replaces both, so a test never reaches a real installation:
        # a child process cannot hide ProgramFiles, because Windows gives it back.
        if ($env:TPI_DOCKER_SEARCH_ROOTS) {
            return @($env:TPI_DOCKER_SEARCH_ROOTS -split ';' | Where-Object { $_ })
        }
        return @(@($env:ProgramFiles, $env:LOCALAPPDATA) | Where-Object { $_ })
    }
    function Find-InDockerRoots([string]$machinePath, [string]$userPath) {
        # The first existing file: <root>\<machinePath> (machine-wide layout) or <root>\<userPath> (per user).
        foreach ($root in (Get-DockerRoots)) {
            foreach ($candidate in @((Join-Path $root $machinePath), (Join-Path $root $userPath))) {
                if (Test-Path -LiteralPath $candidate -PathType Leaf) { return $candidate }
            }
        }
        return $null
    }
    function Find-DockerClient() {
        # The docker client of this machine: the PATH first, then the two folders Docker Desktop uses.
        $found = Get-Command docker -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($found) { return $found.Source }
        return Find-InDockerRoots 'Docker\Docker\resources\bin\docker.exe' 'Programs\DockerDesktop\resources\bin\docker.exe'
    }
    function Find-DesktopExe() {
        # The Docker Desktop executable, for the versions whose command line has no "docker desktop" command.
        return Find-InDockerRoots 'Docker\Docker\Docker Desktop.exe' 'Programs\DockerDesktop\Docker Desktop.exe'
    }
@@INSTALL_CORE@@

    # Printed after an error that stops before the code of the web page is used (empty without a code).
    $noteCodeNotUsed = @@NOTE_CODE_NOT_USED@@
    # Printed when the IDE stops after it was started, and once it is up (empty without a code).
    $noteNewCode = @@NOTE_NEW_CODE@@
    # Printed before a download, which can outlast the code of the web page (empty without a code).
    $noteCodeExpiry = @@NOTE_CODE_EXPIRY@@
    function Stop-Launch([string]$code, [string]$title, [string]$fix, [string]$note) {
        # An error that ends the launch: what to fix, the summary and the note about the code. It is the last
        # thing the launcher prints, so it goes straight to its block instead of a [X] line first. The caller
        # returns: this script never closes the window it runs in.
        [void]$errors.Add([pscustomobject]@{ Code = $code; Title = $title; Fix = $fix })
        Write-ErrorBlocks
        Write-Say ""
        Write-Host @@M_SUMMARY_LAUNCH_FAILED@@ -ForegroundColor Red
        if ($note) { Write-Say $note }
    }
    function Get-MemoryText([int64]$bytes) {
        if ($bytes -lt 0) { return '?' }
        return ([string][math]::Round($bytes / 1073741824, 1)) + ' GiB'
    }

    Write-Banner @@M_LAUNCH_SUBTITLE@@
    $runArgs = @(
@@ARGS@@
    )
    $image = $runArgs[$runArgs.Count - 1]
    $launchId = [guid]::NewGuid().ToString('N')
    $wslCeilingMb = Get-WslCeilingMb
    # Resolved first (a lookup, no call to Docker): the recovery below and the watcher use the same client.
    $dockerCommand = Find-DockerClient
    $dockerClient = $dockerCommand
    if ($dockerCommand -and -not (Get-Command docker -CommandType Application -ErrorAction SilentlyContinue)) {
        # Docker Desktop is installed but this window does not have it on its PATH yet: the installer looks for
        # "docker" on the PATH, so it gets the same client for this window only.
        $env:PATH = (Split-Path -Parent $dockerCommand) + [System.IO.Path]::PathSeparator + $env:PATH
    }
    $wslWritten = $false
    $wslOwned = $true
    $wslPath = $env:TPI_WSLCONFIG_PATH
    if (-not $wslPath -and $env:USERPROFILE) { $wslPath = Join-Path $env:USERPROFILE '.wslconfig' }
    if ($wslPath) {
        # A previous launch whose IDE never closed leaves its state behind: the student's file goes back first.
        $wslOwned = Restore-WslOriginal $launchId $true
        if ($wslOwned -and $env:TPI_SKIP_WSLCONFIG -ne '1') {
            # The standard of the course, written before anything looks at Docker.
            $wslTemp = "$wslPath.tpi-tmp"
            try {
                $wslOld = ''
                $wslExists = Test-Path -LiteralPath $wslPath -PathType Leaf
                if ($wslExists) { $wslOld = [System.IO.File]::ReadAllText($wslPath) }
                $wslNew = Set-WslStandard $wslOld
                Save-WslOriginal $wslNew
                [System.IO.File]::WriteAllText($wslTemp, $wslNew, (New-Object System.Text.UTF8Encoding($false)))
                if ($wslExists) {
                    [System.IO.File]::Replace($wslTemp, $wslPath, [NullString]::Value)
                } else {
                    [System.IO.File]::Move($wslTemp, $wslPath)
                }
                $wslWritten = $true
            } catch {
                Remove-Item -LiteralPath $wslTemp -Force -ErrorAction SilentlyContinue
                Write-Warn 'APP-W05' @@M_W05_TEXT@@
            }
        }
    }

    # Docker Desktop closed: it is opened and the launcher waits for its daemon. A daemon that does not come up
    # is reported by the installer below (APP-E04), with what to do.
    $daemonUp = $false
    $memRaw = $null
    if ($dockerCommand) {
        $memRaw = & $dockerCommand info --format '{{.MemTotal}}' 2>$null
        if ($LASTEXITCODE -eq 0) {
            $daemonUp = $true
        } else {
            Write-Info @@M_LABEL_DOCKER_STARTING@@
            # Its own progress lines ("Starting Docker Desktop") stay out of the launcher's output.
            $null = & $dockerCommand desktop start --timeout 180 2>$null
            $opened = ($LASTEXITCODE -eq 0)
            if (-not $opened) {
                $desktopExe = Find-DesktopExe
                if ($desktopExe) {
                    try {
                        Start-Process -FilePath $desktopExe
                        $opened = $true
                    } catch {
                        $opened = $false
                    }
                }
            }
            if ($opened -and (Wait-Daemon)) {
                $daemonUp = $true
                $memRaw = & $dockerCommand info --format '{{.MemTotal}}' 2>$null
            }
            Write-Say ""
        }
    }

    # The IDE is installed when Docker answers and already has this exact image: it is pinned by digest, so a
    # new version of the course is another image and goes through the installer too. A local image id cannot
    # be downloaded, so it counts as installed.
    $installed = $false
    if ($daemonUp) {
        if ($image.Contains('@')) {
            $null = & $dockerCommand image inspect $image 2>$null
            $installed = ($LASTEXITCODE -eq 0)
        } else {
            $installed = $true
        }
    }
    if (-not $installed) {
        # An IDE that is already open is reported before the installer: a failed install must still put the
        # student's WSL settings back, and the restore of this launch would wait for that IDE to close.
        if ($daemonUp) {
            $existing = & $dockerCommand ps -a --filter 'name=^/tpi-desktop$' --format '{{.Names}}' 2>$null
            if ($existing) {
                Stop-Launch 'APP-E14' @@M_E14_TITLE@@ @@M_E14_FIX_WINDOWS@@ $noteCodeNotUsed
                # Only the state this launch created is undone; an older launch keeps its own.
                if ($wslWritten) { $null = Restore-WslOriginal $launchId $false $true }
                return
            }
        }
        # The five steps of the installer, then the memory of WSL and the start.
        $installStep.Total = 7
        if ($daemonUp) {
            Write-Info @@M_LABEL_INSTALLING@@
            if ($noteCodeExpiry) { Write-Info $noteCodeExpiry }
            Write-Say ""
        }
        $null = Install-Ide
        if ($errors.Count -gt 0) {
            if ($noteCodeNotUsed) { Write-Say $noteCodeNotUsed }
            Undo-WslStandard
            return
        }
        # The download fills the VM cache with the layers of the image: it goes back to Windows before the IDE
        # starts.
        Invoke-WslReclaim
    } else {
        $installStep.Total = 2
    }

    Write-Step @@M_STEP_MEMORY@@
    # Before the memory check: restarting WSL would close an IDE that is already open.
    $existing = & $dockerCommand ps -a --filter 'name=^/tpi-desktop$' --format '{{.Names}}' 2>$null
    if ($existing) {
        Stop-Launch 'APP-E14' @@M_E14_TITLE@@ @@M_E14_FIX_WINDOWS@@ $noteCodeNotUsed
        # That IDE is not the one of this launch, so no watcher of this launch will put the file back.
        # Only the state this launch created is undone; an older launch keeps its own.
        if ($wslWritten) { $null = Restore-WslOriginal $launchId $false $true }
        return
    }
    $memParsed = [int64]0
    $memBytes = [int64]-1
    if ([int64]::TryParse(("$memRaw").Trim(), [ref]$memParsed)) { $memBytes = $memParsed }
    $memState = Test-WslStandard $memBytes
    $memDetail = @@M_LABEL_DETECTED@@ + " WSL " + (Get-MemoryText $memBytes) + " - " + @@M_LABEL_LIMIT@@ + " " + [string]$wslCeilingMb + " MB"
    if ($memState -eq 'applied' -or $memState -eq 'usable') {
        Write-Ok $memDetail
    } else {
        # WSL reads its settings only when it starts. The restart is offered, never required: a declined,
        # impossible or failed restart is a warning and the launch goes on. Only a VM below 2 GiB stops it.
        if ($memState -eq 'over') {
            $memWhy = @@M_WSL_OVER@@
        } elseif ($memState -eq 'too-small') {
            $memWhy = @@M_WSL_UNDER@@
        } else {
            $memWhy = @@M_WSL_UNKNOWN@@
        }
        Write-Info ($memWhy.Replace('{memory}', (Get-MemoryText $memBytes)).Replace('{limit}', [string]$wslCeilingMb))
        # A restart only helps when the file on disk sets the standard: written by this launch, or already
        # there (the step was skipped, or the student's own file has the three values).
        $standardOnDisk = $wslWritten
        if (-not $standardOnDisk -and $wslPath -and (Test-Path -LiteralPath $wslPath -PathType Leaf)) {
            try {
                $diskText = [System.IO.File]::ReadAllText($wslPath)
                $standardOnDisk = ((Remove-WslMarkerText (Set-WslStandard $diskText)) -eq (Remove-WslMarkerText $diskText))
            } catch {
                $standardOnDisk = $false
            }
        }
        $wslCommand = Get-Command wsl -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
        if (-not $standardOnDisk) {
            Write-Warn 'APP-W06' @@M_W06_MISSING@@
        } elseif (-not $wslCommand) {
            Write-Warn 'APP-W06' @@M_W06_FAILED@@
        } else {
            $env:WSL_UTF8 = '1'
            $distros = @(& $wslCommand.Source --list --running --quiet 2>$null | Where-Object { "$_".Trim() })
            if ($distros.Count -gt 0) {
                Write-Info ((@@M_WSL_DISTROS@@).Replace('{distros}', ($distros -join ', ')))
            }
            $answer = $env:TPI_RESTART_ANSWER
            if (-not $answer) {
                try { $answer = Read-Host @@M_WSL_RESTART_PROMPT@@ } catch { $answer = '' }
            }
            # Only a yes agrees, in any of the three languages; anything else, an empty answer included, declines.
            $answerText = "$answer".Trim().ToLowerInvariant()
            $yes = @('y', 'yes', 's', 'si', ('s' + [char]0xED), 'sim')
            if ($yes -notcontains $answerText) {
                Write-Warn 'APP-W06' @@M_W06_DECLINED@@
            } else {
                Write-Info @@M_WSL_RESTARTING@@
                $null = & $dockerCommand desktop stop --timeout 120 2>$null
                if ($LASTEXITCODE -ne 0) {
                    Write-Warn 'APP-W06' @@M_W06_NO_CLI@@
                } else {
                    & $wslCommand.Source --shutdown 2>$null
                    Start-Sleep -Seconds 2
                    $endsAt = (Get-Date).AddSeconds(30)
                    while ($true) {
                        $still = @(& $wslCommand.Source --list --running --quiet 2>$null | Where-Object { "$_".Trim() })
                        if ($still.Count -eq 0) { break }
                        if ((Get-Date) -ge $endsAt) { break }
                        Start-Sleep -Seconds 2
                    }
                    # Microsoft's "8 second rule": the WSL virtual machine is not ready before that.
                    Start-Sleep -Seconds 8
                    $null = & $dockerCommand desktop start --timeout 180 2>$null
                    if (-not (Wait-Daemon)) {
                        # Without a daemon nothing can start: this is the one failure of the restart that stops.
                        Stop-Launch 'APP-E04' @@M_E04_TITLE@@ @@M_E04_FIX_WINDOWS@@ $noteCodeNotUsed
                        Undo-WslStandard
                        return
                    }
                    $memRaw = & $dockerCommand info --format '{{.MemTotal}}' 2>$null
                    $memParsed = [int64]0
                    $memBytes = [int64]-1
                    if ([int64]::TryParse(("$memRaw").Trim(), [ref]$memParsed)) { $memBytes = $memParsed }
                    $memState = Test-WslStandard $memBytes
                    $memDetail = @@M_LABEL_DETECTED@@ + " WSL " + (Get-MemoryText $memBytes) + " - " + @@M_LABEL_LIMIT@@ + " " + [string]$wslCeilingMb + " MB"
                    if ($memState -eq 'applied' -or $memState -eq 'usable') {
                        Write-Ok $memDetail
                    } else {
                        Write-Warn 'APP-W06' @@M_W06_FAILED@@
                    }
                }
            }
        }
        if ($memState -ne 'too-small' -and $memState -ne 'applied' -and $memState -ne 'usable') {
            Write-Info @@M_WSL_CONTINUING@@
        }
    }
    if ($memState -eq 'too-small') {
        # The IDE cannot start below 2 GiB: the one memory case that stops the launch.
        Stop-Launch 'APP-E19' @@M_E19_TITLE@@ ((@@M_E19_FIX_WINDOWS@@).Replace('{memory}', (Get-MemoryText $memBytes))) $noteCodeNotUsed
        Undo-WslStandard
        return
    }

    # The reviewer launcher asks for its code and ticket here, after the install (empty in the others).
@@CODE_PROMPT@@    Write-Step @@M_STEP_START@@
    # One fixed folder and fixed names, so launches never pile up files that the running IDE still holds open.
    $launchDir = Join-Path ([System.IO.Path]::GetTempPath()) 'tpi-desktop-launch'
    $null = New-Item -ItemType Directory -Path $launchDir -Force -ErrorAction SilentlyContinue
    Get-ChildItem -LiteralPath $launchDir -File -ErrorAction SilentlyContinue |
        Where-Object { $_.LastWriteTime -lt (Get-Date).AddDays(-1) } |
        Remove-Item -Force -ErrorAction SilentlyContinue
    $outFile = Join-Path $launchDir 'launch.out'
    $errFile = Join-Path $launchDir 'launch.err'
    try {
        [System.IO.File]::WriteAllText($outFile, '')
        [System.IO.File]::WriteAllText($errFile, '')
    } catch {
        # An older IDE still holds the fixed pair: use another pair in the same folder.
        $suffix = [guid]::NewGuid().ToString('N')
        $outFile = Join-Path $launchDir "launch-$suffix.out"
        $errFile = Join-Path $launchDir "launch-$suffix.err"
    }
    $proc = $null
    try {
        $proc = Start-Process -FilePath $dockerCommand -ArgumentList ($runArgs -join ' ') -WindowStyle Hidden -PassThru -RedirectStandardOutput $outFile -RedirectStandardError $errFile -ErrorAction Stop
        $null = $proc.Handle
    } catch {
        $proc = $null
    }
    if (-not $proc) {
        # The IDE was not started: the student's own settings go back now, and the code was not used.
        Stop-Launch 'APP-E18' @@M_E18_TITLE@@ @@M_E18_FIX@@ $noteCodeNotUsed
        Undo-WslStandard
        return
    }
    # An IDE that stops inside this window failed to start; one that is still running is up.
    $animate = -not [Console]::IsOutputRedirected
    $spinner = @('|', '/', '-', '\')
    $tick = 0
    $waitUntil = (Get-Date).AddMilliseconds(@@WAIT_MS@@)
    while ((Get-Date) -lt $waitUntil) {
        if ($proc.WaitForExit(250)) { break }
        if ($animate) {
            [Console]::Write("`r    " + $spinner[$tick % 4] + " " + @@M_LABEL_WAITING@@ + " " + [string][math]::Floor($tick / 4) + "s")
        }
        $tick++
    }
    if ($animate) { [Console]::Write("`r" + (' ' * 70) + "`r") }
    if (-not $proc.HasExited) {
        Write-Ok @@M_OK_STARTED@@
        Write-Info @@M_HINT_STOP@@
        Write-Info @@M_HINT_NO_WINDOW@@
        if ($noteNewCode) { Write-Info $noteNewCode }
        Remove-Item -LiteralPath $outFile, $errFile -Force -ErrorAction SilentlyContinue
        # The hidden watcher gives the VM cache back while the IDE is open, and puts the student's own settings
        # back when the IDE ends (when this launch wrote them). It starts on every launch, because the cache
        # grows whatever the file says. Its files carry the launch id, so a watcher of an older launch can
        # neither hide nor delete the files of this one.
        $watchFile = Join-Path $launchDir ('wsl-restore-' + $launchId + '.ps1')
        $startedFile = Join-Path $launchDir ('wsl-restore-' + $launchId + '.started')
        try {
            # A marker left by an older process at this exact path would hide a watcher that does not start.
            Remove-Item -LiteralPath $startedFile -Force -ErrorAction SilentlyContinue
            [System.IO.File]::WriteAllText($watchFile, ($watchHead + $restoreText + $watchTail), (New-Object System.Text.UTF8Encoding($false)))
            Start-Process -FilePath (Get-Process -Id $PID).Path -WindowStyle Hidden -ArgumentList @('-NoProfile', '-NonInteractive', '-ExecutionPolicy', 'Bypass', '-File', ('"' + $watchFile + '"'), $proc.Id, $launchId, ('"' + $wslPath + '"'), ('"' + $dockerCommand + '"'))
            for ($i = 0; $i -lt 10; $i++) {
                if (Test-Path -LiteralPath $startedFile -PathType Leaf) { break }
                Start-Sleep -Milliseconds 500
            }
            if (-not (Test-Path -LiteralPath $startedFile -PathType Leaf)) {
                if ($wslWritten) { Write-Warn 'APP-W07' @@M_W07_TEXT@@ }
            }
        } catch {
            if ($wslWritten) { Write-Warn 'APP-W07' @@M_W07_TEXT@@ }
        }
        return
    }
    $proc.WaitForExit()
    $appStatus = $proc.ExitCode
    if ($null -eq $appStatus) { $appStatus = 1 }
    $errText = ''
    foreach ($file in @($outFile, $errFile)) {
        if (Test-Path -LiteralPath $file) {
            foreach ($line in @(Get-Content -LiteralPath $file -Tail 20 -ErrorAction SilentlyContinue)) {
                Write-Host ("    docker: " + $line)
                if ($file -eq $errFile) { $errText += "$line`n" }
            }
        }
    }
    Remove-Item -LiteralPath $outFile, $errFile -Force -ErrorAction SilentlyContinue
    Undo-WslStandard
    if ($appStatus -eq 0) {
        Write-Ok @@M_OK_CLOSED@@
    } elseif ($appStatus -eq 3) {
        Stop-Launch 'APP-E15' @@M_E15_TITLE@@ @@M_E15_FIX_WINDOWS@@ $noteNewCode
    } elseif ($appStatus -eq 4) {
        Stop-Launch 'APP-E16' @@M_E16_TITLE@@ @@M_E16_FIX_WINDOWS@@ $noteNewCode
    } elseif ($appStatus -eq 5 -or $appStatus -eq 6) {
        Stop-Launch 'APP-E17' @@M_E17_TITLE@@ @@M_E17_FIX_WINDOWS@@ $noteNewCode
    } elseif ($appStatus -eq 125 -and $errText -match 'is already in use') {
        Stop-Launch 'APP-E14' @@M_E14_TITLE@@ @@M_E14_FIX_WINDOWS@@ $noteCodeNotUsed
    } else {
        Stop-Launch 'APP-E18' @@M_E18_TITLE@@ @@M_E18_FIX@@ $noteNewCode
    }
}
