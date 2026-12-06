[CmdletBinding()]
param(
  [Parameter(Mandatory)] [string]$Repo,
  [Parameter(Mandatory)] [ValidateSet('hello-maven', 'hello-node')] [string]$Sample,
  [int]$TimeoutSec = 180
)

$ErrorActionPreference = 'Continue'
. (Join-Path $PSScriptRoot 'container-try-common.ps1')
$deadline = (Get-Date).AddSeconds($TimeoutSec)
$source = Join-Path $Repo "images/ide/samples/$Sample"

while ((Get-Date) -lt $deadline) {
  foreach ($session in @(Get-TryMockSessionIds)) {
    foreach ($id in @(docker ps -q --no-trunc --filter "label=$TrySessionLabel=$session" --filter 'label=tpi.role=ide')) {
      cmd /c "tar -C `"$($TryRepo)/images/ide/samples`" -cf - $Sample | docker exec -i --user 1000:1000 $id tar -xf - -C /workspace"
      if ($LASTEXITCODE -eq 0) { exit 0 }
    }
  }
  Start-Sleep -Seconds 2
}
exit 1
