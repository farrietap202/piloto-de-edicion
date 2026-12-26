# Piloto de edición: espera los encargos del teléfono y arranca Claude Code, con tu cuenta, para hacerlos.
# Mientras espera no usa Claude. Para quitarlo, borra piloto.cmd de la carpeta de Inicio y cierra esta ventana.
$carpeta = Join-Path $env:LOCALAPPDATA 'Piloto'
$guion = Join-Path $carpeta 'piloto.ps1'
$conexion = Join-Path $carpeta 'conexion.json'
$trabajo = Join-Path $carpeta 'trabajo'
New-Item -ItemType Directory -Force -Path $trabajo | Out-Null
Set-Location $trabajo
[Console]::OutputEncoding = New-Object Text.UTF8Encoding $false
$Host.UI.RawUI.WindowTitle = 'Piloto'

# Con una clave de API en el PC, Claude Code cobraría a esa clave en vez de usar la suscripción.
Remove-Item Env:ANTHROPIC_API_KEY, Env:ANTHROPIC_AUTH_TOKEN, Env:CLAUDE_CODE_EFFORT_LEVEL -ErrorAction SilentlyContinue
# Si tu plan no tiene el modelo elegido, es mejor saberlo que usar otro sin avisar.
$env:CLAUDE_CODE_DISABLE_MODEL_ACCESS_FALLBACK = '1'
$modelos = 'claude-haiku-5-5', 'claude-sonnet-5-6', 'claude-opus-5-6'
$esfuerzos = 'low', 'medium', 'high'

# Una sola ventana a la vez. Si hay otra cerrándose, espera a que acabe.
$turno = New-Object Threading.Mutex $false, 'PilotoDeEdicion'
try { $mio = $turno.WaitOne(8000) } catch [Threading.AbandonedMutexException] { $mio = $true }
if (-not $mio) { exit }

function Avisar($texto) { Write-Host ((Get-Date -Format 'HH:mm') + '  ' + $texto) }

$version = (Get-Item $guion).LastWriteTimeUtc
$hecho = ''
$rechazado = $false
Avisar 'Listo. Toca Editar con CapCut en el teléfono. Puedes minimizar esta ventana, pero no la cierres.'
while ($true) {
    if ((Get-Item $guion).LastWriteTimeUtc -ne $version) {
        $turno.ReleaseMutex()
        Start-Process (Join-Path ([Environment]::GetFolderPath('Startup')) 'piloto.cmd')
        exit
    }
    try {
        $servidor = (Get-Content $conexion -Raw | ConvertFrom-Json).mcpServers.piloto
        $base = $servidor.url -replace '/mcp$', ''
        $cabeceras = @{ Authorization = $servidor.headers.Authorization }
        $encargo = Invoke-RestMethod -Uri "$base/encargo" -Headers $cabeceras -TimeoutSec 5
        $rechazado = $false
    } catch {
        # Lo normal: el teléfono solo escucha mientras hay un encargo.
        if ($_.Exception.Response -and [int]$_.Exception.Response.StatusCode -eq 401 -and -not $rechazado) {
            $rechazado = $true
            Avisar 'El teléfono no acepta esta llave. Vuelve a enviar la conexión desde la app.'
        }
        Start-Sleep -Seconds 2
        continue
    }
    if (-not $encargo.id -or $encargo.id -eq $hecho -or $modelos -notcontains $encargo.version -or $esfuerzos -notcontains $encargo.esfuerzo) {
        Start-Sleep -Seconds 2
        continue
    }
    $hecho = $encargo.id
    Avisar "Encargo recibido. $($encargo.version) está trabajando."
    $claude = Get-Command claude -ErrorAction SilentlyContinue | Select-Object -First 1 -ExpandProperty Source
    if (-not $claude) { $claude = Join-Path $HOME '.local\bin\claude.exe' }
    try {
        # Solo puede usar las herramientas del teléfono: ni archivos ni órdenes del PC.
        $salida = & $claude -p 'Haz el encargo que hay en mi telefono con piloto' --model $encargo.version --effort $encargo.esfuerzo --output-format json --mcp-config $conexion --strict-mcp-config --allowedTools mcp__piloto --tools= --no-session-persistence 2>&1 | Out-String
    } catch {
        $salida = 'No encuentro Claude Code en el PC. Instálalo e inicia sesión.'
    }
    $salida = $salida.Trim()
    try {
        $datos = $salida -split "`n" | Where-Object { $_.StartsWith('{') } | Select-Object -Last 1 | ConvertFrom-Json
        if ($datos.modelUsage) { Avisar ('Modelo usado: ' + (@($datos.modelUsage.PSObject.Properties.Name) -join ', ')) }
        if ($datos.result) { $salida = $datos.result }
    } catch { }
    if ($salida.Length -gt 500) { $salida = $salida.Substring($salida.Length - 500) }
    Avisar $salida
    try {
        # Si el trabajo acabó bien, el teléfono ya no escucha y este aviso se pierde.
        $cuerpo = [Text.Encoding]::UTF8.GetBytes((@{ id = $encargo.id; texto = $salida } | ConvertTo-Json -Compress))
        Invoke-RestMethod -Uri "$base/fin" -Method Post -Headers $cabeceras -Body $cuerpo -ContentType 'application/json' -TimeoutSec 60 | Out-Null
    } catch { }
}
