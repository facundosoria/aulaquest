<#
.SYNOPSIS
  Cleans up after scripts\container-try.ps1 (or container-try.sh): safe to run more than once.

.DESCRIPTION
  - Stops the app container tpi-desktop ONLY when it runs the demo image (label
    org.tpi.environment=demo-local); any other tpi-desktop is left alone and reported.
  - Removes the containers, networks and volumes of the sessions the try's mock backend created
    (label tpi.session=<id of a session of that mock>), and nothing labelled with any other session.
    When the try's mock is no longer running, its sessions cannot be known: nothing is removed and
    the remaining tpi.session resources are listed instead.
  - Removes the try's data volume (tpi-try-data) when a try was recorded, and stops the try's mock
    (only a process whose command line is this checkout's out\try\mock-server.mjs).
  Nothing else is removed: no image, no other container, network or volume.

.EXAMPLE
  powershell -ExecutionPolicy Bypass -File scripts\container-try-cleanup.ps1
#>
[CmdletBinding()]
param()

$ErrorActionPreference = 'Continue'
. (Join-Path $PSScriptRoot 'container-try-common.ps1')

$state = Read-TryState
$recorded = ($null -ne $state) -or (Test-Path $TryBashMarker)

# --- 1. the sessions of the try (asked before the mock stops) ------------------------------------
$mockIds = @(Get-TryMockProcessIds $state)
$sessionIds = @()
if ($mockIds.Count -gt 0) { $sessionIds = @(Get-TryMockSessionIds) }

# --- 2. the app container (it removes its own session containers and networks when it stops) ----
# JSON, not an `index` template with a quoted key: Windows PowerShell 5.1 drops inner double quotes
# when it passes the template to docker, the template fails and the app would be silently skipped.
$labels = docker container inspect --format '{{json .Config.Labels}}' $TryAppContainer 2>$null
if ($LASTEXITCODE -eq 0) {
  $environment = ''
  try { $environment = [string](($labels -join '') | ConvertFrom-Json).'org.tpi.environment' } catch { }
  if ($environment -eq 'demo-local') {
    Write-Host "Stopping the demo app ($TryAppContainer)..."
    $null = docker stop --time 30 $TryAppContainer
    $null = docker rm -f $TryAppContainer 2>$null
  } else {
    Write-Host "Left alone: the container $TryAppContainer is not the demo image (environment '$environment')." -ForegroundColor Yellow
  }
}

# --- 3. what is left of the try's sessions (the workspace volumes, or everything after a crash) --
$removed = 0
foreach ($id in $sessionIds) {
  $filter = "label=$TrySessionLabel=$id"
  foreach ($c in @(docker ps -aq --no-trunc --filter $filter)) { if ($c) { $null = docker rm -f $c; $removed++ } }
  foreach ($n in @(docker network ls -q --no-trunc --filter $filter)) { if ($n) { $null = docker network rm $n; $removed++ } }
  foreach ($v in @(docker volume ls -q --filter $filter)) { if ($v) { $null = docker volume rm $v; $removed++ } }
}
if ($mockIds.Count -gt 0) {
  Write-Host ("The try's mock created {0} session(s); removed {1} of their container(s), network(s) and volume(s)." -f `
      $sessionIds.Count, $removed)
} else {
  $left = @(docker volume ls -q --filter "label=$TrySessionLabel") + @(docker ps -aq --filter "label=$TrySessionLabel")
  Write-Host "The try's mock is not running, so its sessions are unknown: no session resource was touched." -ForegroundColor Yellow
  if ($left.Count -gt 0) {
    Write-Host "Resources labelled $TrySessionLabel on this Docker (yours to review): docker volume ls --filter label=$TrySessionLabel"
  }
}

# --- 4. the try's data volume -------------------------------------------------------------------
$null = docker volume inspect $TryVolume 2>$null
if ($LASTEXITCODE -eq 0) {
  if ($recorded) {
    $null = docker volume rm $TryVolume
  } else {
    Write-Host "Left alone: the volume $TryVolume (no record of a try). Remove it with: docker volume rm $TryVolume" -ForegroundColor Yellow
  }
}

# --- 5. the mock backend ------------------------------------------------------------------------
foreach ($processId in $mockIds) {
  Stop-Process -Id $processId -Force -ErrorAction SilentlyContinue
  Write-Host "Mock backend stopped (process $processId)."
}
if (Get-NetTCPConnection -LocalPort $TryMockPort -State Listen -ErrorAction SilentlyContinue) {
  Write-Host "Port $TryMockPort is still in use by a process that is not the try's mock: left alone." -ForegroundColor Yellow
}

if (Test-Path $TryStateFile) { Remove-Item $TryStateFile -Force }
if (Test-Path $TryBashMarker) { Remove-Item $TryBashMarker -Force }
Write-Host 'Clean.'
