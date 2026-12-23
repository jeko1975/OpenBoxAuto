# Compila OpenBoxAuto tenendo SDK, cache di Gradle e chiavi di debug su E:\Android (C: e' piccolo).
# Uso:  .\build.ps1            -> APK di debug in app\build\outputs\apk\debug\
#       .\build.ps1 clean      -> qualsiasi task Gradle
param([string[]]$Tasks = @('assembleDebug'))

$ErrorActionPreference = 'Stop'
$env:JAVA_HOME         = 'C:\Program Files\Eclipse Adoptium\jdk-21.0.8.9-hotspot'
$env:ANDROID_HOME      = 'E:\Android\Sdk'
$env:GRADLE_USER_HOME  = 'E:\Android\gradle-home'
$env:ANDROID_USER_HOME = 'E:\Android\user-home'
# Senza questa riga Gradle fallisce con "Unable to establish loopback connection":
# Java crea i socket locali nella cartella temporanea, che qui non e' utilizzabile.
New-Item -ItemType Directory -Force 'E:\Android\tmp' | Out-Null
$env:JAVA_TOOL_OPTIONS = '-Djdk.net.unixdomain.tmpdir=E:\Android\tmp'

if (-not (Test-Path "$PSScriptRoot\local.properties")) {
    'sdk.dir=E\:\\Android\\Sdk' | Out-File -Encoding ascii "$PSScriptRoot\local.properties"
}

# Gradle scrive avvisi su stderr: con 'Stop' PowerShell 5.1 li tratterebbe come errori fatali.
$ErrorActionPreference = 'Continue'
& 'E:\Android\gradle-8.14.9\bin\gradle.bat' -p $PSScriptRoot --console=plain @Tasks
exit $LASTEXITCODE
