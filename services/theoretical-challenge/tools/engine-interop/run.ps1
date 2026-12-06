param(
    [Parameter(Mandatory = $true)]
    [string]$MotorCheckout
)

$ErrorActionPreference = 'Stop'
$motorSha = '5dd652bf7be61490ea3af436c048e05974706c44'
$g04Root = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$motorRoot = (Resolve-Path $MotorCheckout).Path

function Invoke-Checked([string]$File, [string[]]$Arguments, [string]$WorkingDirectory) {
    Push-Location $WorkingDirectory
    try {
        & $File @Arguments
        if ($LASTEXITCODE -ne 0) {
            throw "El comando terminó con código $LASTEXITCODE`: $File $($Arguments -join ' ')"
        }
    } finally {
        Pop-Location
    }
}

function Get-MavenCommand([string]$Root) {
    $wrapper = Join-Path $Root 'mvnw.cmd'
    if ((Test-Path -LiteralPath $wrapper) -and (Test-Path -LiteralPath (Join-Path $Root '.mvn\wrapper\maven-wrapper.properties'))) {
        return $wrapper
    }
    $maven = Get-Command mvn.cmd -ErrorAction SilentlyContinue
    if (-not $maven) {
        $maven = Get-Command mvn -ErrorAction SilentlyContinue
    }
    if (-not $maven) {
        throw "No se encontró mvnw.cmd ni Maven instalado para compilar $Root."
    }
    return $maven.Source
}

$actualMotorSha = (& git -C $motorRoot rev-parse HEAD).Trim()
if ($LASTEXITCODE -ne 0 -or $actualMotorSha -ne $motorSha) {
    throw "Se requiere Motor en $motorSha; encontrado $actualMotorSha."
}
$motorChanges = & git -C $motorRoot status --porcelain --untracked-files=no
if ($LASTEXITCODE -ne 0 -or $motorChanges) {
    throw 'El checkout de Motor debe estar limpio en sus archivos versionados.'
}

$scratch = Join-Path ([IO.Path]::GetTempPath()) ('g04-engine-interop-' + [guid]::NewGuid())
New-Item -ItemType Directory -Path $scratch | Out-Null
try {
    $g04Maven = Get-MavenCommand $g04Root
    $motorMaven = Get-MavenCommand $motorRoot
    Invoke-Checked $g04Maven @('-q', '-DskipTests', 'test-compile') $g04Root
    Invoke-Checked $motorMaven @('-q', '-DskipTests', 'package') $motorRoot

    $g04ClasspathFile = Join-Path $scratch 'g04-classpath.txt'
    $motorClasspathFile = Join-Path $scratch 'motor-classpath.txt'
    Invoke-Checked $g04Maven @('-q', 'dependency:build-classpath', '-DincludeScope=test', "-Dmdep.outputFile=$g04ClasspathFile") $g04Root
    Invoke-Checked $motorMaven @('-q', 'dependency:build-classpath', '-DincludeScope=test', "-Dmdep.outputFile=$motorClasspathFile") $motorRoot

    $classpath = @(
        (Join-Path $g04Root 'target/classes'),
        (Join-Path $g04Root 'target/test-classes'),
        (Join-Path $motorRoot 'target/classes'),
        (Get-Content -Raw -LiteralPath $g04ClasspathFile).Trim(),
        (Get-Content -Raw -LiteralPath $motorClasspathFile).Trim()
    ) -join ';'
    $compileArgs = Join-Path $scratch 'javac.args'
    $utf8 = New-Object System.Text.UTF8Encoding($false)
    $compileLines = @('-encoding', 'UTF-8', '-cp', ('"' + $classpath.Replace('\', '/') + '"'), '-d', ('"' + $scratch.Replace('\', '/') + '"'), ('"' + (Join-Path $PSScriptRoot 'EngineInteropProbe.java').Replace('\', '/') + '"'))
    [IO.File]::WriteAllLines($compileArgs, $compileLines, $utf8)
    Invoke-Checked 'javac' @("@$compileArgs") $g04Root
    $runtimeClasspath = "$scratch;$classpath"
    $runArgs = Join-Path $scratch 'java.args'
    $runLines = @('-cp', ('"' + $runtimeClasspath.Replace('\', '/') + '"'), 'EngineInteropProbe')
    [IO.File]::WriteAllLines($runArgs, $runLines, $utf8)
    $interopLog = Join-Path $scratch 'interop.log'
    Push-Location $g04Root
    $previousErrorActionPreference = $ErrorActionPreference
    try {
        $ErrorActionPreference = 'Continue'
        & java "@$runArgs" *> $interopLog
        $javaExitCode = $LASTEXITCODE
        if ($javaExitCode -ne 0) {
            Get-Content -LiteralPath $interopLog -Tail 60
            throw "El probe de interoperabilidad terminó con código $javaExitCode."
        }
    } finally {
        $ErrorActionPreference = $previousErrorActionPreference
        Pop-Location
    }
    $pass = Select-String -LiteralPath $interopLog -Pattern '^PASS:' | Select-Object -Last 1
    if (-not $pass) {
        Get-Content -LiteralPath $interopLog -Tail 60
        throw 'El probe terminó sin emitir la línea PASS esperada.'
    }
    $pass.Line
} finally {
    $resolvedScratch = [IO.Path]::GetFullPath($scratch)
    $tempRoot = [IO.Path]::GetFullPath([IO.Path]::GetTempPath()).TrimEnd('\', '/') + [IO.Path]::DirectorySeparatorChar
    if (-not $resolvedScratch.StartsWith($tempRoot, [StringComparison]::OrdinalIgnoreCase) -or
        [IO.Path]::GetFileName($resolvedScratch) -notlike 'g04-engine-interop-*') {
        throw "La ruta temporal no es segura para limpiar: $resolvedScratch"
    }
    Remove-Item -LiteralPath $scratch -Recurse -Force
}
