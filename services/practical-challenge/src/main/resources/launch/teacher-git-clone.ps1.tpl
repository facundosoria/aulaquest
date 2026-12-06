# TPI Practical Challenge - clone a challenge template on the teacher's PC.
# Supported: Windows PowerShell 5.1 and PowerShell 7.
# Paste the generated command in a PowerShell window. It reads the one-use bootstrap from the
# command (never the reusable credential), exchanges it over TLS, stores the device credential in
# Git Credential Manager and clones the clean URL. The reusable credential never appears in the
# command, the clone URL, .git/config, the output, the logs or the environment.
& {
$ErrorActionPreference='Stop'
$ProgressPreference='SilentlyContinue'
$VerbosePreference='SilentlyContinue'
$DebugPreference='SilentlyContinue'
$InformationPreference='SilentlyContinue'
Set-PSDebug -Off
Set-StrictMode -Off
$exchangeUrl=@@EXCHANGE_URL@@
$cloneUrl=@@CLONE_URL@@
$bootstrap=@@BOOTSTRAP@@
$git=Get-Command git -CommandType Application -ErrorAction SilentlyContinue|Select-Object -First 1
if (-not $git) { Write-Host @@NO_GIT@@; return }
$target=@@FOLDER@@
if (Test-Path -LiteralPath $target) { Write-Host @@TARGET_EXISTS@@; return }
$saved=@{}
Get-ChildItem Env: | Where-Object { $_.Name -match '^(GIT_TRACE|GIT_CURL_VERBOSE|GCM_TRACE|GCM_DEBUG|GIT_CONFIG_(COUNT|KEY_|VALUE_))' } | ForEach-Object { $saved[$_.Name]=$_.Value }
foreach ($k in @($saved.Keys)) { Remove-Item -LiteralPath ('Env:'+$k) -ErrorAction SilentlyContinue }
$saved['GIT_TERMINAL_PROMPT']=[Environment]::GetEnvironmentVariable('GIT_TERMINAL_PROMPT','Process')
$saved['GCM_INTERACTIVE']=[Environment]::GetEnvironmentVariable('GCM_INTERACTIVE','Process')
[Environment]::SetEnvironmentVariable('GIT_TERMINAL_PROMPT','0','Process')
[Environment]::SetEnvironmentVariable('GCM_INTERACTIVE','never','Process')
$tls=$null
try { $tls=[Net.ServicePointManager]::SecurityProtocol; [Net.ServicePointManager]::SecurityProtocol=[Net.SecurityProtocolType]::Tls12 } catch { $tls=$null }
$bearer=$null
try {
& $git.Source credential-manager --version *> $null
if ($LASTEXITCODE -ne 0) { Write-Host @@NO_GCM@@; return }
$payload=@{bootstrap_code=$bootstrap}|ConvertTo-Json -Compress
try { $answer=irm -Method Post -Uri $exchangeUrl -ContentType 'application/json' -Body $payload -MaximumRedirection 0 -TimeoutSec 30 } catch { Write-Host @@EXCHANGE_FAILED@@; return }
$bearer=$answer.bearer_token
$clonePath=([Uri]$cloneUrl).AbsolutePath
$challengeSegment='/challenges/'+$answer.challenge_id+'/'
if ([string]::IsNullOrWhiteSpace($bearer) -or $bearer -notmatch '^[A-Za-z0-9_-]{32,}$' -or [string]::IsNullOrWhiteSpace($answer.challenge_id) -or -not $clonePath.ToLowerInvariant().Contains($challengeSegment.ToLowerInvariant())) { Write-Host @@EXCHANGE_FAILED@@; return }
$hostName=([Uri]$cloneUrl).Authority
$repoPath=([Uri]$cloneUrl).AbsolutePath.TrimStart([char]'/')
$credential="protocol=https`nhost=$hostName`npath=$repoPath`nusername=teacher-git`npassword=$bearer`n`n"
$credential|& $git.Source credential-manager store *> $null
if ($LASTEXITCODE -ne 0) { Write-Host @@STORE_FAILED@@; return }
& $git.Source -c credential.helper= -c credential.helper=manager -c credential.useHttpPath=true clone $cloneUrl $target
if ($LASTEXITCODE -ne 0) { Write-Host @@CLONE_FAILED@@; return }
$configPath=Join-Path (Join-Path $target '.git') 'config'
$section="`n[credential]`n`thelper =`n`thelper = manager`n`tuseHttpPath = true`n`tusername = teacher-git`n"
$configOk=$false
try { $configPath=(Resolve-Path -LiteralPath $configPath).Path; [System.IO.File]::AppendAllText($configPath,$section,[System.Text.UTF8Encoding]::new($false)); $configOk=$true } catch { $configOk=$false }
if ($configOk) { Write-Host @@CLONED@@ } else { Write-Host @@CONFIG_FAILED@@ }
} finally {
$bearer=$null
$credential=$null
$payload=$null
$answer=$null
$bootstrap=$null
if ($null -ne $tls) { [Net.ServicePointManager]::SecurityProtocol=$tls }
foreach ($k in $saved.Keys) { if ($null -eq $saved[$k]) { Remove-Item -LiteralPath ('Env:'+$k) -ErrorAction SilentlyContinue } else { [Environment]::SetEnvironmentVariable($k,$saved[$k],'Process') } }
}
}
