# Shared by scripts\container-try.ps1 and scripts\container-try-cleanup.ps1 (dot-sourced).
$TryRepo = Split-Path -Parent $PSScriptRoot
$TryImage = 'tpi-desktop-container:demo'
$TryAppContainer = 'tpi-desktop'
# Its own data volume, so a try never touches the tpi-desktop-data volume of a real run.
$TryVolume = 'tpi-try-data'
$TryMockPort = 8089
$TryStateDir = Join-Path $TryRepo 'out\try'
$TryStateFile = Join-Path $TryStateDir 'state.json'
$TryMockBundle = Join-Path $TryStateDir 'mock-server.mjs'
$TryPrinterBundle = Join-Path $TryStateDir 'print-run-command.mjs'
$TryMockLog = Join-Path $TryStateDir 'mock.log'
$TryCommandFile = Join-Path $TryStateDir 'run-command.txt'
# The marker the bash twin leaves while it runs (and after its shell died before cleaning up).
$TryBashMarker = Join-Path $TryStateDir 'state.sh'
# Every container, network and volume of an assessment session carries this label (DSK-011).
$TrySessionLabel = 'tpi.session'

function Test-TryMockProcess([int]$ProcessId) {
  # The try's mock only: the full path of THIS checkout's bundle (the bash twin starts it with
  # forward slashes), never another checkout's or another node process.
  $process = Get-CimInstance Win32_Process -Filter "ProcessId=$ProcessId" -ErrorAction SilentlyContinue
  if ($null -eq $process -or $null -eq $process.CommandLine) { return $false }
  $commandLine = $process.CommandLine.Replace('/', '\').ToLowerInvariant()
  return $commandLine.Contains($TryMockBundle.ToLowerInvariant())
}

# The processes of the try's mock: the recorded one and whatever listens on the mock port, if it is
# the try's mock.
function Get-TryMockProcessIds($State) {
  $candidates = @()
  if ($null -ne $State -and $State.mockPid) { $candidates += [int]$State.mockPid }
  $listener = Get-NetTCPConnection -LocalPort $TryMockPort -State Listen -ErrorAction SilentlyContinue
  $candidates += @($listener | ForEach-Object { [int]$_.OwningProcess })
  @($candidates | Select-Object -Unique | Where-Object { Test-TryMockProcess $_ })
}

# The sessions the try's mock created: their ids are the tpi.session label values of the demo's
# containers, networks and volumes. Only asked when the listener is the try's mock.
function Get-TryMockSessionIds {
  try {
    $state = Invoke-RestMethod -Uri "http://127.0.0.1:$TryMockPort/__mock/state" -TimeoutSec 3
    @($state.sessions | ForEach-Object { [string]$_.sessionId } | Where-Object { $_ -match '^[A-Za-z0-9-]+$' })
  } catch {
    @()
  }
}

function Save-TryState([hashtable]$State) {
  $State | ConvertTo-Json -Depth 4 | Set-Content -Path $TryStateFile -Encoding ASCII
}

function Read-TryState {
  if (-not (Test-Path $TryStateFile)) { return $null }
  Get-Content -Path $TryStateFile -Raw | ConvertFrom-Json
}
