<#
Genera un ejecutable de Windows autocontenido (no requiere Java instalado en la PC destino).

Uso:
    powershell -ExecutionPolicy Bypass -File packaging\empaquetar.ps1
    powershell -ExecutionPolicy Bypass -File packaging\empaquetar.ps1 -Instalador   # ademas genera un instalador .exe (requiere WiX Toolset)
    powershell -ExecutionPolicy Bypass -File packaging\empaquetar.ps1 -Prueba       # version de prueba: solo local, base limpia con admin / admin123

Version de prueba (-Prueba): no se conecta a la nube y guarda sus datos en %USERPROFILE%\.cremerias-pos-prueba,
aparte de una caja de verdad. Se llama PuntoVentaCremerias-Prueba.

Numero de version: sale de pom.xml. Cada vez que se arma una version normal sube solo el ultimo numero
(1.1.0 -> 1.1.1), porque con el mismo numero Windows no actualiza y no se sabe que caja esta atrasada.
Sube al repositorio el pom.xml que cambio, para que la siguiente entrega no repita el numero.
La de prueba no lo cambia.

Resultado:
    target\dist\image\PuntoVentaCremerias\   -> carpeta portable, copiar/zipear y correr PuntoVentaCremerias.exe
    target\dist\installer\                   -> instalador .exe (solo con -Instalador)
#>
param(
    [switch]$Instalador,
    [switch]$Prueba
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

function Find-Jpackage {
    if ($env:JAVA_HOME -and (Test-Path "$env:JAVA_HOME\bin\jpackage.exe")) {
        return "$env:JAVA_HOME\bin\jpackage.exe"
    }
    $candidatos = Get-ChildItem "C:\Program Files\Java\*\bin\jpackage.exe", "C:\Program Files\Eclipse Adoptium\*\bin\jpackage.exe" -ErrorAction SilentlyContinue
    if ($candidatos) { return $candidatos[0].FullName }
    throw "No se encontro jpackage.exe. Instala un JDK 17+ o define JAVA_HOME."
}

$jpackage = Find-Jpackage
$nombre = if ($Prueba) { "PuntoVentaCremerias-Prueba" } else { "PuntoVentaCremerias" }
$opcionesJava = if ($Prueba) { @("--java-options", "-Dcremerias.soloLocal=true") } else { @() }
Write-Host "Usando jpackage: $jpackage"

# La primera <version> despues del nombre del proyecto; las demas son de las librerias.
$pom = Join-Path $root "pom.xml"
$pomAntes = [IO.File]::ReadAllText($pom)
$busca = [regex]'(<artifactId>puntoVentaCremerias</artifactId>[\s\S]*?<version>)(\d+)\.(\d+)\.(\d+)(</version>)'
$hallada = $busca.Match($pomAntes)
if (-not $hallada.Success) { throw "pom.xml debe traer la version con tres numeros, por ejemplo 1.1.0" }
$mayor = $hallada.Groups[2].Value; $medio = $hallada.Groups[3].Value; $ultimo = [int]$hallada.Groups[4].Value
# Si algo falla en cualquier paso no se armo nada: el numero no se gasta.
trap {
    if (-not $Prueba) { [IO.File]::WriteAllText($pom, $pomAntes, (New-Object Text.UTF8Encoding $false)) }
    break
}
if (-not $Prueba) { $ultimo++ }
$version = "$mayor.$medio.$ultimo"
if (-not $Prueba) {
    $pomNuevo = $busca.Replace($pomAntes, ('${1}' + $version + '${5}'), 1)
    [IO.File]::WriteAllText($pom, $pomNuevo, (New-Object Text.UTF8Encoding $false))
}
Write-Host "Version: $version"

Write-Host "`n== Compilando (sin pruebas) =="
& .\mvnw.cmd -q clean package "-Dmaven.test.skip=true"
if ($LASTEXITCODE -ne 0) { throw "Fallo la compilacion" }

Write-Host "`n== Reuniendo dependencias =="
Remove-Item -Recurse -Force "target\app-input" -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force "target\app-input" | Out-Null
& .\mvnw.cmd -q dependency:copy-dependencies "-DoutputDirectory=target\app-input" "-DincludeScope=runtime"
if ($LASTEXITCODE -ne 0) { throw "Fallo copiando dependencias" }

$appJar = Get-ChildItem "target\puntoVentaCremerias-*.jar" | Select-Object -First 1
Copy-Item $appJar.FullName "target\app-input\"

Write-Host "`n== Generando app-image (carpeta portable con Java incluido) =="
Remove-Item -Recurse -Force "target\dist\image" -ErrorAction SilentlyContinue
& $jpackage `
    --type app-image `
    --jlink-options "--strip-debug --no-man-pages --no-header-files --generate-cds-archive" `
    --input "target\app-input" `
    --dest "target\dist\image" `
    --name $nombre `
    @opcionesJava `
    --main-jar $appJar.Name `
    --main-class "com.cremerias.puntoventa.Launcher" `
    --icon "packaging\icon.ico" `
    --app-version $version `
    --vendor "Cremerias Chinos" `
    --description "Punto de venta Cremerias Chinos"
if ($LASTEXITCODE -ne 0) { throw "Fallo jpackage (app-image)" }

# Arranque rapido: se abre una vez con datos aparte, recorre las pantallas sola y Java guarda lo que cargo.
# Si algo falla aqui, la caja sirve igual: solo abre un poco mas lento.
Write-Host "`n== Preparando el arranque rapido (se abre y se cierra sola, no la toques) =="
$carpeta = Join-Path $root "target\dist\image\$nombre"
$cfg = Join-Path $carpeta "app\$nombre.cfg"
$guardado = Join-Path $carpeta "app\arranque.jsa"
$datosAparte = Join-Path $root "target\arranque-datos"
Remove-Item -Recurse -Force $datosAparte -ErrorAction SilentlyContinue
# Java revisa la hora de cada archivo y el instalador solo guarda segundos pares: se deja la misma en todos.
Get-ChildItem (Join-Path $carpeta "app") -Filter *.jar | ForEach-Object { $_.IsReadOnly = $false; $_.LastWriteTime = [datetime]"2026-01-01T12:00:00" }
$antes = $env:JAVA_TOOL_OPTIONS
try {
    $env:JAVA_TOOL_OPTIONS = "-XX:ArchiveClassesAtExit=`"$guardado`" -Dcremerias.prepararArranque=true -Dcremerias.soloLocal=true `"-Dcremerias.home=$datosAparte`""
    $abierta = Start-Process (Join-Path $carpeta "$nombre.exe") -PassThru
    if (-not $abierta.WaitForExit(90000)) { taskkill /T /F /PID $abierta.Id | Out-Null }
} finally {
    $env:JAVA_TOOL_OPTIONS = $antes
}
if (Test-Path $guardado) {
    # Dentro de la carpeta instalada; si no le sirve a esa computadora, Java lo ignora y abre normal.
    $texto = [IO.File]::ReadAllText($cfg)
    $texto = $texto.Replace("[JavaOptions]", "[JavaOptions]`r`njava-options=-XX:SharedArchiveFile=`$APPDIR\arranque.jsa")
    [IO.File]::WriteAllText($cfg, $texto, (New-Object Text.UTF8Encoding $false))
    Write-Host "Arranque rapido listo"
} else {
    Write-Warning "No se pudo preparar el arranque rapido. La caja sirve igual, solo abre un poco mas lento."
}

Write-Host "`nListo: target\dist\image\$nombre\$nombre.exe"
if ($Prueba) { Write-Host "Usuario: admin   Contrasena: admin123" }

if ($Instalador) {
    Write-Host "`n== Generando instalador .exe (requiere WiX Toolset) =="
    Remove-Item -Recurse -Force "target\dist\installer" -ErrorAction SilentlyContinue
    # Sale de la carpeta que ya se armo arriba, con su arranque rapido.
    & $jpackage `
        --type exe `
        --app-image "target\dist\image\$nombre" `
        --dest "target\dist\installer" `
        --name $nombre `
        --icon "packaging\icon.ico" `
        --app-version $version `
        --vendor "Cremerias Chinos" `
        --description "Punto de venta Cremerias Chinos" `
        --win-shortcut `
        --win-menu `
        --win-dir-chooser
    if ($LASTEXITCODE -ne 0) { throw "Fallo jpackage (instalador). Esta instalado WiX Toolset?" }
    Write-Host "`nListo: target\dist\installer\"
}

if (-not $Prueba) {
    Write-Host "`nEsta es la version $version. Falta subir pom.xml al repositorio con ese numero."
    Write-Host "Cuando este instalada en la sede, avisa a las demas en: Estado de las cajas > Avisar de version nueva."
}
