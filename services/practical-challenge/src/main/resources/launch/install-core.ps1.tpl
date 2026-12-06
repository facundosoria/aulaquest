    # ----- AulaQuest practical IDE installer (shared core) -----
    # The checks and the download of the IDE image. install.ps1 runs them on their own and run.ps1 / open.ps1
    # run them when this computer does not have the IDE yet, so both commands behave exactly the same.
    # This text is pasted inside the script block of both scripts: it only defines values and functions.
    $installImage = @@IMAGE@@
    $minRam = @@MIN_RAM_GB@@
    $minDisk = @@MIN_DISK_GB@@
    $minCpu = @@MIN_CPU_CORES@@
    $recRam = @@REC_RAM_GB@@
    $recDisk = @@REC_DISK_GB@@
    $recCpu = @@REC_CPU_CORES@@
    $minDockerMajor = @@MIN_DOCKER_MAJOR@@
    $minDockerMinor = @@MIN_DOCKER_MINOR@@
    $minWindowsBuild = @@MIN_WINDOWS_BUILD@@

    $errors = [System.Collections.ArrayList]::new()
    $warnings = [System.Collections.ArrayList]::new()
    # Steps are numbered "[n/total]"; the script that runs the core sets the total.
    $installStep = @{ No = 0; Total = 5 }

    function Write-Say([string]$text) { Write-Host $text }
    function Write-Ok([string]$text) { Write-Host "[OK] $text" -ForegroundColor Green }
    # A line that tells what is going on, under the current step.
    function Write-Info([string]$text) { Write-Host $text -ForegroundColor Cyan }
    # A passed check prints "[OK] Detected: ..."; a failed one prints only its [X] line.
    function Write-Detected([bool]$passed, [string]$text) {
        if ($passed) { Write-Ok $text }
    }
    function Write-Warn([string]$code, [string]$text) {
        [void]$warnings.Add($text)
        Write-Host "[!] $text ($code)" -ForegroundColor Yellow
    }
    function Add-Error([string]$code, [string]$title, [string]$fix) {
        foreach ($item in $errors) {
            if ($item.Code -eq $code) { return }
        }
        [void]$errors.Add([pscustomobject]@{ Code = $code; Title = $title; Fix = $fix })
        Write-Host "[X] $code  $title" -ForegroundColor Red
    }
    function Write-Indented([string]$text) {
        foreach ($line in ($text -split "`n")) { Write-Host ("      " + $line) }
    }
    function Write-Step([string]$text) {
        $installStep.No = $installStep.No + 1
        if ($installStep.No -gt 1) { Write-Say "" }
        Write-Host ("[" + $installStep.No + "/" + $installStep.Total + "] " + $text)
    }
    function Write-ErrorBlocks() {
        foreach ($item in $errors) {
            Write-Say ""
            Write-Host ("[X] " + $item.Code + "  " + $item.Title) -ForegroundColor Red
            Write-Say ""
            Write-Host ("    " + @@M_LABEL_HOWTO@@)
            Write-Indented $item.Fix
        }
    }
    function Write-Banner([string]$subtitle) {
        $banner = @'
    _         _        ___                  _     ___ ____  _____
   / \  _   _| | __ _ / _ \ _   _  ___  ___| |_  |_ _|  _ \| ____|
  / _ \| | | | |/ _` | | | | | | |/ _ \/ __| __|  | || | | |  _|
 / ___ \ |_| | | (_| | |_| | |_| |  __/\__ \ |_   | || |_| | |___
/_/   \_\__,_|_|\__,_|\__\_\\__,_|\___||___/\__| |___|____/|_____|
'@
        Write-Host $banner
        Write-Say ""
        Write-Say $subtitle
        Write-Say ""
    }

    # Checks this computer and downloads the IDE image: five steps. When a check or the download fails it
    # prints what to fix and leaves the codes in $errors; nothing is downloaded while there are errors.
    function Install-Ide() {
        Write-Step @@M_STEP_SYSTEM@@
        $arch = $env:PROCESSOR_ARCHITECTURE
        if ($env:PROCESSOR_ARCHITEW6432) { $arch = $env:PROCESSOR_ARCHITEW6432 }
        $build = [Environment]::OSVersion.Version.Build
        $systemOk = $true
        $systemDetail = @@M_LABEL_DETECTED@@ + " Windows " + $build + " " + $arch
        if (($arch -ne 'AMD64') -or ($build -lt $minWindowsBuild)) { $systemOk = $false }
        Write-Detected $systemOk $systemDetail
        if ($arch -ne 'AMD64') {
            Add-Error 'APP-E01' @@M_E01_TITLE@@ @@M_E01_FIX_WINDOWS@@
        }
        if ($build -lt $minWindowsBuild) {
            Add-Error 'APP-E02' @@M_E02_TITLE@@ @@M_E02_FIX_WINDOWS@@
        }

        Write-Step @@M_STEP_DOCKER@@
        $dockerReady = $false
        $docker = Get-Command docker -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
        if (-not $docker) {
            Add-Error 'APP-E03' @@M_E03_TITLE@@ @@M_E03_FIX_WINDOWS@@
        } else {
            $null = & docker info 2>&1
            if ($LASTEXITCODE -ne 0) {
                Add-Error 'APP-E04' @@M_E04_TITLE@@ @@M_E04_FIX_WINDOWS@@
            } else {
                $dockerReady = $true
                $serverVersion = (& docker version --format '{{.Server.Version}}' 2>$null)
                $parts = ($serverVersion -split '\.')
                $major = 0
                $minor = 0
                if ($parts.Count -ge 1) { [void][int]::TryParse($parts[0], [ref]$major) }
                if ($parts.Count -ge 2) { [void][int]::TryParse($parts[1], [ref]$minor) }
                $versionBad = ($major -lt $minDockerMajor) -or (($major -eq $minDockerMajor) -and ($minor -lt $minDockerMinor))
                $osType = (& docker info --format '{{.OSType}}' 2>$null)
                $osBad = ($osType -ne 'linux')
                Write-Detected (-not ($versionBad -or $osBad)) (@@M_LABEL_DETECTED@@ + " Docker " + $serverVersion)
                if ($versionBad) { Add-Error 'APP-E06' @@M_E06_TITLE@@ @@M_E06_FIX_WINDOWS@@ }
                if ($osBad) { Add-Error 'APP-E07' @@M_E07_TITLE@@ @@M_E07_FIX_WINDOWS@@ }
            }
        }

        Write-Step @@M_STEP_WSL@@
        $wslOk = $true
        $wsl = Get-Command wsl.exe -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
        if (-not $wsl) {
            $wslOk = $false
        } else {
            $null = & wsl.exe --version 2>&1
            if ($LASTEXITCODE -ne 0) { $wslOk = $false }
        }
        if ($wslOk) {
            Write-Ok (@@M_LABEL_DETECTED@@ + " WSL 2")
        } else {
            Add-Error 'APP-E07' @@M_E07_TITLE@@ @@M_E07_FIX_WINDOWS@@
        }

        Write-Step @@M_STEP_RESOURCES@@
        $ramBytes = (Get-CimInstance Win32_ComputerSystem -ErrorAction SilentlyContinue).TotalPhysicalMemory
        if (-not $ramBytes) { $ramBytes = 0 }
        $ramGb = [int][math]::Round($ramBytes / 1GB)
        $cores = [Environment]::ProcessorCount
        $drive = $env:SystemDrive
        if (-not $drive) { $drive = 'C:' }
        $freeBytes = 0
        $logical = Get-CimInstance Win32_LogicalDisk -Filter ("DeviceID='" + $drive + "'") -ErrorAction SilentlyContinue
        if ($logical) { $freeBytes = $logical.FreeSpace }
        $diskGb = [int][math]::Floor($freeBytes / 1GB)
        $ramDetail = @@M_LABEL_DETECTED@@ + " RAM " + $ramGb + " GB - " + @@M_LABEL_MINIMUM@@ + " " + $minRam + " GB, " + @@M_LABEL_RECOMMENDED@@ + " " + $recRam + " GB"
        $cpuDetail = @@M_LABEL_DETECTED@@ + " CPU " + $cores + " - " + @@M_LABEL_MINIMUM@@ + " " + $minCpu + ", " + @@M_LABEL_RECOMMENDED@@ + " " + $recCpu
        $diskDetail = @@M_LABEL_DETECTED@@ + " Disk " + $diskGb + " GB - " + @@M_LABEL_MINIMUM@@ + " " + $minDisk + " GB, " + @@M_LABEL_RECOMMENDED@@ + " " + $recDisk + " GB"
        # The three checks print their line first and the recommendation warnings follow together.
        $ramLow = $false
        $cpuLow = $false
        $diskLow = $false
        if ($ramGb -lt $minRam) {
            Add-Error 'APP-E08' @@M_E08_TITLE@@ @@M_E08_FIX_WINDOWS@@
        } else {
            Write-Ok $ramDetail
            $ramLow = ($ramGb -lt $recRam)
        }
        if ($cores -lt $minCpu) {
            Add-Error 'APP-E09' @@M_E09_TITLE@@ @@M_E09_FIX_WINDOWS@@
        } else {
            Write-Ok $cpuDetail
            $cpuLow = ($cores -lt $recCpu)
        }
        if ($diskGb -lt $minDisk) {
            Add-Error 'APP-E10' @@M_E10_TITLE@@ @@M_E10_FIX_WINDOWS@@
        } else {
            Write-Ok $diskDetail
            $diskLow = ($diskGb -lt $recDisk)
        }
        if ($ramLow) { Write-Warn 'APP-W01' @@M_W01_TEXT@@ }
        if ($cpuLow) { Write-Warn 'APP-W02' @@M_W02_TEXT@@ }
        if ($diskLow) { Write-Warn 'APP-W03' @@M_W03_TEXT@@ }

        # Nothing is downloaded while there are errors: the blocks below say what to fix first.
        if ($errors.Count -eq 0) {
            Write-Step @@M_STEP_IMAGE@@
            $existing = (& docker ps -a --filter 'name=^/tpi-desktop$' --format '{{.Names}}' 2>$null)
            if ($existing) { Write-Warn 'APP-W04' @@M_W04_TEXT@@ }
            if (-not $installImage) {
                Write-Say @@M_PULL_SKIP@@
            } else {
                $pullOut = [System.IO.Path]::GetTempFileName()
                $pullErr = [System.IO.Path]::GetTempFileName()
                $pull = Start-Process -FilePath $docker.Source -ArgumentList @('pull', $installImage) -NoNewWindow -PassThru -RedirectStandardOutput $pullOut -RedirectStandardError $pullErr
                $null = $pull.Handle
                $animate = -not [Console]::IsOutputRedirected
                $spinner = @('|', '/', '-', '\')
                $tick = 0
                while (-not $pull.HasExited) {
                    if ($animate) {
                        # docker prints no byte counts when it is not on a terminal, only one line per layer:
                        # the bar is the share of layers finished, an estimate that can pause on a big layer.
                        $text = ''
                        try {
                            $stream = [System.IO.File]::Open($pullOut, 'Open', 'Read', 'ReadWrite')
                            $reader = New-Object System.IO.StreamReader($stream)
                            $text = $reader.ReadToEnd()
                            $reader.Close()
                        } catch { $text = '' }
                        $layers = [regex]::Matches($text, 'Pulling fs layer').Count
                        $finished = [regex]::Matches($text, 'Pull complete|Already exists').Count
                        $pct = 0
                        if ($layers -gt 0) { $pct = [int][math]::Floor(100 * $finished / $layers) }
                        if ($pct -gt 99) { $pct = 99 }
                        $fill = [int][math]::Floor($pct / 5)
                        $bar = ('#' * $fill) + ('-' * (20 - $fill))
                        [Console]::Write("`r    [" + $bar + "] " + $pct.ToString().PadLeft(3) + "% " + $spinner[$tick % 4])
                    }
                    $tick++
                    Start-Sleep -Milliseconds 250
                }
                $pull.WaitForExit()
                $pullCode = $pull.ExitCode
                if ($animate) { [Console]::Write("`r" + (' ' * 40) + "`r") }
                if ($pullCode -eq 0) {
                    Write-Ok @@M_OK_IMAGE@@
                } else {
                    Add-Error 'APP-E12' @@M_E12_TITLE@@ @@M_E12_FIX_WINDOWS@@
                    $lastLine = (Get-Content $pullErr -ErrorAction SilentlyContinue | Select-Object -Last 1)
                    if ($lastLine) { Write-Host ("    docker: " + $lastLine) }
                }
                Remove-Item $pullOut, $pullErr -ErrorAction SilentlyContinue
            }
        }

        if ($errors.Count -gt 0) {
            Write-ErrorBlocks
            Write-Say ""
            Write-Host @@M_SUMMARY_FAILED@@ -ForegroundColor Red
        }
    }
    # ----- end of the shared core -----
