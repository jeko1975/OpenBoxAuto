# Installa OpenBoxAuto sopra la versione che c'e' gia', dichiarando il Play Store come provenienza.
#
# Perche': in auto Android Auto puo' nascondere le app che non risultano installate dal Play Store, e la sua
# opzione "Origini sconosciute" non vale per le app fatte come questa (Android for Cars App Library).
# La provenienza si perde a ogni aggiornamento fatto in un altro modo: per tenerla, aggiornare sempre da qui.
#
# Le impostazioni restano: lo script non disinstalla mai. Se la firma e' diversa Android rifiuta e non cambia niente.
# Su ColorOS (Realme, Oppo, OnePlus) il sistema scrive comunque "pc" e lo script lo dice.
#
# Uso:  .\tools\installa.ps1                          l'unico telefono collegato, APK di debug appena compilato
#       .\tools\installa.ps1 -Telefono <seriale>      se i telefoni collegati sono piu' di uno
#       .\tools\installa.ps1 -SoloLettura             dice la provenienza registrata, senza installare
param(
    [string]$Telefono = '',
    [string]$Apk = '',
    [switch]$SoloLettura
)

$ErrorActionPreference = 'Continue'
$adb = 'E:\Android\Sdk\platform-tools\adb.exe'
$app = 'dev.openboxauto'
$play = 'com.android.vending'
if (-not $Apk) { $Apk = Join-Path (Split-Path $PSScriptRoot) 'app\build\outputs\apk\debug\app-debug.apk' }

$collegati = @(& $adb devices | Where-Object { $_ -match '^(\S+)\s+device$' } | ForEach-Object { ($_ -split '\s+')[0] })
if (-not $Telefono) {
    if ($collegati.Count -ne 1) {
        Write-Host "Telefoni collegati: $($collegati.Count). Scegline uno con -Telefono <seriale>."
        $collegati | ForEach-Object { Write-Host "  $_" }
        exit 1
    }
    $Telefono = $collegati[0]
}
if ($collegati -notcontains $Telefono) { Write-Host "Telefono $Telefono non collegato."; exit 1 }

function Get-Stato {
    $righe = & $adb -s $Telefono shell dumpsys package $app
    $stato = @{ versione = ''; provenienza = ''; avviata = '' }
    foreach ($r in $righe) {
        if (-not $stato.versione -and $r -match '^\s*versionName=(\S+)') { $stato.versione = $Matches[1] }
        if (-not $stato.provenienza -and $r -match '^\s*installerPackageName=(\S+)') { $stato.provenienza = $Matches[1] }
        if (-not $stato.avviata -and $r -match 'initiatingPackageName=(\S+)') { $stato.avviata = $Matches[1] }
    }
    return $stato
}

function Show-Stato([string]$quando, $s) {
    $p = if ($s.provenienza) { $s.provenienza } else { 'nessuna' }
    $extra = if ($s.avviata) { ", avviata da $($s.avviata)" } else { '' }
    Write-Host "${quando}: versione $($s.versione), provenienza $p$extra"
}

$modello = (& $adb -s $Telefono shell getprop ro.product.model | Out-String).Trim()
$android = (& $adb -s $Telefono shell getprop ro.build.version.release | Out-String).Trim()
Write-Host "Telefono: $modello, Android $android"
$prima = Get-Stato
if (-not $prima.versione) { Write-Host 'OpenBoxAuto non e'' installata.' } else { Show-Stato 'Prima' $prima }
if ($SoloLettura) { exit 0 }

if (-not (Test-Path -LiteralPath $Apk)) { Write-Host "Manca l'APK: $Apk (compilalo con build.ps1)."; exit 1 }
Write-Host "Installo $Apk"
$esito = (& $adb -s $Telefono install -r -i $play $Apk | Out-String).Trim()
Write-Host $esito
if ($esito -notmatch '(?m)^Success') {
    Write-Host 'NON installata: sul telefono resta la versione di prima, con le sue impostazioni. Non disinstallarla.'
    exit 1
}

$dopo = Get-Stato
Show-Stato 'Dopo' $dopo

# Il servizio di prima usa ancora l'APK vecchio: lo si ferma e lo riavvia l'app (attivita' presente solo nella build di debug).
& $adb -s $Telefono shell pkill -f openboxauto_shell | Out-Null
& $adb -s $Telefono shell am start --display 0 -n "$app/.DebugServiceActivity" --ez start true | Out-Null

if ($dopo.provenienza -eq $play) {
    Write-Host 'Fatto: risulta installata dal Play Store. Ora scollega e ricollega l''auto.'
    exit 0
}
Write-Host "Installata, ma il telefono non ha accettato la provenienza: risulta '$($dopo.provenienza)'."
exit 2
