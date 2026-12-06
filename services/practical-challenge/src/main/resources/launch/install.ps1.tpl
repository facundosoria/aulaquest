# AulaQuest practical IDE installer for Windows PowerShell 5.1 and PowerShell 7.
# It checks this computer and downloads the IDE image. It does not install Docker or WSL, does not ask
# for administrator rights and does not write anything outside what "docker pull" does.
# Everything is inside a script block that never closes the window, so it is safe to pipe into iex.
& {
    $ErrorActionPreference = 'Continue'
@@INSTALL_CORE@@

    Write-Banner @@M_BANNER_SUBTITLE@@
    $null = Install-Ide
}
