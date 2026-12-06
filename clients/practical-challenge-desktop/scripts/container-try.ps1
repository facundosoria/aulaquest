<#
.SYNOPSIS
  Try the containerized Assessment App (demo) on this computer, then clean up.

.DESCRIPTION
  1. Checks Docker, the demo images and that nothing of a previous try is left.
  2. Builds tpi-desktop-container:demo if it is missing (or with -Rebuild).
  3. Starts the mock backend on this computer (port 8089) and mints a pairing code.
  4. Prints the ready `docker run` for PowerShell (and puts the one-line form on the clipboard).
  5. Waits for Enter, then runs scripts\container-try-cleanup.ps1: stops the demo app container,
     removes the containers, networks and volumes of the sessions the try's mock created (label
     tpi.session=<their ids>, nothing else), removes the try's data volume and stops the mock.

  With -NoWait it stops after step 4; run scripts\container-try-cleanup.ps1 yourself afterwards.
  With -NoBuild it never builds: a missing image stops the try with the build command to run.
  With -Stack node the mock delivers the Node stack (alias `node`); with -Stack composed it delivers
  the Java + Node stack of HU23-C (aliases `maven` and `node`). While the try waits, H copies the
  sample project of the stack (hello-node for node and composed, hello-maven for maven) into the
  workspace of the running IDE, so `cd hello-node; npm ci; npm test` can be tried at once.
  See docs/container-mode.md, "Try it yourself".

.EXAMPLE
  powershell -ExecutionPolicy Bypass -File scripts\container-try.ps1
#>
[CmdletBinding()]
param(
  [switch]$Rebuild,
  [switch]$NoBuild,
  [switch]$NoWait,
  # The stack the mock delivers: maven (the default), node, or composed (Java + Node, HU23-C).
  [ValidateSet('maven', 'node', 'composed')]
  [string]$Stack = 'maven',
  # Another tag of a demo build (the default is the one the docs build).
  [string]$Image = ''
)

# Native commands report through $LASTEXITCODE; 'Stop' would turn their stderr into exceptions in
# Windows PowerShell 5.1.
$ErrorActionPreference = 'Continue'
. (Join-Path $PSScriptRoot 'container-try-common.ps1')
if ($Image -ne '') { $TryImage = $Image }
$TrySample = if ($Stack -eq 'maven') { 'hello-maven' } else { 'hello-node' }

function Stop-Try([string]$Message) {
  Write-Host $Message -ForegroundColor Red
  exit 1
}

# --- 1. prerequisites ---------------------------------------------------------------------------
$null = docker version --format '{{.Server.Version}}' 2>$null
if ($LASTEXITCODE -ne 0) { Stop-Try 'Docker is not running (or not installed). Start Docker Desktop and try again.' }
if ($Rebuild -and $NoBuild) { Stop-Try '-Rebuild and -NoBuild cannot be used together.' }
if ((Test-Path $TryStateFile) -or (Test-Path $TryBashMarker)) {
  Stop-Try "A previous try was not cleaned up. Run: powershell -ExecutionPolicy Bypass -File scripts\container-try-cleanup.ps1"
}
if (Get-NetTCPConnection -LocalPort $TryMockPort -State Listen -ErrorAction SilentlyContinue) {
  Stop-Try "Port $TryMockPort is already in use (another mock backend?). Stop it and try again."
}
$null = docker container inspect $TryAppContainer 2>$null
if ($LASTEXITCODE -eq 0) {
  Stop-Try "A container named $TryAppContainer exists. Close the app (or run: docker stop $TryAppContainer) and try again."
}
$null = docker volume inspect $TryVolume 2>$null
if ($LASTEXITCODE -eq 0) {
  Stop-Try "The volume $TryVolume already exists (left by an earlier try?). Remove it with: docker volume rm $TryVolume"
}
foreach ($devImage in 'tpi-ide:dev', 'tpi-egress-proxy:dev', 'tpi-editor-gateway:dev') {
  $null = docker image inspect $devImage 2>$null
  if ($LASTEXITCODE -ne 0) {
    Stop-Try "The demo needs the image $devImage. Build the platform images first: npm run ide:build; npm run egress:build; npm run editor-gateway:build"
  }
}
if (-not (Test-Path (Join-Path $TryRepo 'node_modules\esbuild'))) {
  Stop-Try 'Install the dependencies first: npm ci'
}

# --- 2. the app image ---------------------------------------------------------------------------
$null = docker image inspect $TryImage 2>$null
$imageMissing = $LASTEXITCODE -ne 0
if ($imageMissing -and $NoBuild) {
  Stop-Try "The image $TryImage is missing. Build it first (from the repository root): docker build -f docker/desktop/Dockerfile --build-arg TPI_ENV=demo-local -t $TryImage ."
}
if ($Rebuild -or $imageMissing) {
  Write-Host "Building $TryImage. This may take several minutes (the first build downloads Electron and Debian packages); later builds take seconds. Use -NoBuild to skip building." -ForegroundColor Yellow
  docker build -f (Join-Path $TryRepo 'docker\desktop\Dockerfile') --build-arg TPI_ENV=demo-local -t $TryImage $TryRepo
  if ($LASTEXITCODE -ne 0) { Stop-Try "The build of $TryImage failed (see above)." }
}
$imageId = (docker image inspect --format '{{.Id}}' $TryImage).Trim()
$imageLabels = docker image inspect --format '{{json .Config.Labels}}' $TryImage
$imageEnvironment = ''
try { $imageEnvironment = [string](($imageLabels -join '') | ConvertFrom-Json).'org.tpi.environment' } catch { }
if ($imageEnvironment -ne 'demo-local') {
  Stop-Try "$TryImage is not a demo build (environment '$imageEnvironment'): the try needs --build-arg TPI_ENV=demo-local."
}

# --- 3. mock backend + pairing code -------------------------------------------------------------
New-Item -ItemType Directory -Force -Path $TryStateDir | Out-Null
$esbuild = Join-Path $TryRepo 'node_modules\esbuild\bin\esbuild'
& node $esbuild (Join-Path $TryRepo 'mock-server\src\main.ts') --bundle --platform=node --format=esm `
  "--tsconfig=$(Join-Path $TryRepo 'mock-server\tsconfig.json')" "--outfile=$TryMockBundle" --log-level=warning
if ($LASTEXITCODE -ne 0) { Stop-Try 'The mock backend could not be built.' }
& node $esbuild (Join-Path $TryRepo 'mock-server\src\try-run-command-main.ts') --bundle --platform=node --format=esm `
  "--tsconfig=$(Join-Path $TryRepo 'mock-server\tsconfig.json')" "--outfile=$TryPrinterBundle" --log-level=warning
if ($LASTEXITCODE -ne 0) { Stop-Try 'The command printer could not be built.' }

# The cleanup removes only the sessions this mock creates (their ids are the tpi.session labels).
# The mock reads MOCK_STACK; without -Stack maven the environment is left as it is.
if ($Stack -ne 'maven') { $env:MOCK_STACK = $Stack }
$mock = Start-Process -FilePath 'node' -ArgumentList "`"$TryMockBundle`"" -WorkingDirectory $TryRepo `
  -NoNewWindow -PassThru -RedirectStandardOutput $TryMockLog -RedirectStandardError "$TryMockLog.err"
Save-TryState @{
  mockPid   = $mock.Id
  volume    = $TryVolume
  startedAt = (Get-Date).ToString('o')
}

function New-TryCode {
  for ($i = 0; $i -lt 40; $i++) {
    try {
      $minted = Invoke-RestMethod -Method Post -Uri "http://127.0.0.1:$TryMockPort/__mock/pairing-code" `
        -ContentType 'application/json' -Body '{}' -TimeoutSec 2
      if ($minted.code) { return [string]$minted.code }
    } catch {
      Start-Sleep -Milliseconds 500
    }
  }
  return $null
}

# --- 4. the command ------------------------------------------------------------------------------
# Mints a code, prints the command for it and puts the one-line form on the clipboard.
function Show-TryCommand {
  $code = New-TryCode
  if ($null -eq $code) {
    & (Join-Path $PSScriptRoot 'container-try-cleanup.ps1')
    Stop-Try "The mock backend did not answer (see $TryMockLog)."
  }
  $printer = @('--image', $imageId, '--code', $code, '--volume', $TryVolume, '--shell', 'powershell')
  $multi = (& node $TryPrinterBundle @printer --layout multi) -join "`n"
  $multiExit = $LASTEXITCODE
  $single = (& node $TryPrinterBundle @printer --layout single) -join ' '
  if ($multiExit -ne 0 -or $LASTEXITCODE -ne 0 -or [string]::IsNullOrWhiteSpace($single)) {
    & (Join-Path $PSScriptRoot 'container-try-cleanup.ps1')
    Stop-Try 'The docker command could not be built.'
  }
  Set-Content -Path $TryCommandFile -Value $single -Encoding ASCII
  try { Set-Clipboard -Value $single } catch { }

  Write-Host ''
  Write-Host "Mock backend running on http://127.0.0.1:$TryMockPort. Pairing code (valid 5 minutes, single use): $code"
  Write-Host ''
  Write-Host 'Paste this in ANOTHER PowerShell window (the one-line form is on your clipboard):' -ForegroundColor Cyan
  Write-Host ''
  Write-Host $multi
  Write-Host ''
  Write-Host 'The app window appears; accept the consent and wait for the editor. Close the app window when done.'
}

# Copies the sample into /workspace of the running IDE of this try's sessions, as the student (uid
# 1000). `cmd /c` carries the tar bytes through the pipe untouched. Only the IDE containers labelled
# with a session of this try's mock are touched.
function Copy-TrySample {
  $samples = Join-Path $TryRepo 'images/ide/samples'
  $copied = $false
  foreach ($session in Get-TryMockSessionIds) {
    $ids = @(docker ps -q --no-trunc --filter "label=$TrySessionLabel=$session" --filter 'label=tpi.role=ide')
    foreach ($id in $ids) {
      cmd /c "tar -C `"$samples`" -cf - $TrySample | docker exec -i --user 1000:1000 $id tar -xf - -C /workspace"
      if ($LASTEXITCODE -eq 0) {
        Write-Host "Copied $TrySample to /workspace/$TrySample. In the IDE terminal: cd $TrySample"
        $copied = $true
      }
    }
  }
  if (-not $copied) { Write-Host 'No running IDE of this try found yet: wait for the editor and try again.' -ForegroundColor Yellow }
}

Show-TryCommand
if ($NoWait) {
  # Pairing starts the IDE asynchronously. Keep the sample copy automatic for the
  # one-shot mode used by Docker Desktop, so the workspace is ready without H.
  $copyScript = Join-Path $PSScriptRoot 'container-try-copy-sample.ps1'
  Start-Process -WindowStyle Hidden -FilePath 'powershell.exe' -ArgumentList @(
    '-ExecutionPolicy', 'Bypass', '-File', $copyScript,
    '-Repo', $TryRepo, '-Sample', $TrySample
  ) | Out-Null
  Write-Host 'Clean up afterwards with: powershell -ExecutionPolicy Bypass -File scripts\container-try-cleanup.ps1'
  exit 0
}
# finally also runs on Ctrl+C, so an interrupted wait still cleans up.
try {
  while ($true) {
    Write-Host ''
    $answer = Read-Host "Press Enter here to clean up (it also stops the app if it is still open), type N and Enter for a new pairing code (when the app says the pairing did not complete), or H and Enter to copy $TrySample into the running IDE"
    if ($answer -match '^\s*h\s*$') {
      Copy-TrySample
      continue
    }
    if ($answer -notmatch '^\s*n\s*$') { break }
    $null = docker container inspect $TryAppContainer 2>$null
    if ($LASTEXITCODE -eq 0) {
      Write-Host "Close the app window first (or run: docker stop $TryAppContainer), then type N again." -ForegroundColor Yellow
      continue
    }
    Show-TryCommand
  }
} finally {
  & (Join-Path $PSScriptRoot 'container-try-cleanup.ps1')
}
