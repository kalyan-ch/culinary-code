# Builds culinaryCode (API + UI) and runs both as scheduled tasks: they start at logon, restart
# if they crash, and keep the PC awake while running. Postgres is the docker-compose container
# (restart: always), so Docker Desktop must start at login. Same ports and layout as
# install-macos.sh; see the README.
#   .\deploy\install-windows.ps1             install or update
#   .\deploy\install-windows.ps1 uninstall   stop and remove
# Run from an elevated PowerShell once so the firewall rule can be added.
# If scripts are blocked: powershell -ExecutionPolicy Bypass -File .\deploy\install-windows.ps1
param([string]$Action = "install", [string]$Name)
$ErrorActionPreference = "Stop"

$ApiDir = Split-Path $PSScriptRoot -Parent
$UiDir = if ($env:UI_DIR) { $env:UI_DIR } else { Join-Path $ApiDir "..\culinary-code-ui" }
$UiDir = (Resolve-Path $UiDir).Path
$UiPort = 3100
$ApiPort = 8091
$Url = "http://$($env:COMPUTERNAME.ToLower()).local:$UiPort"
$Logs = Join-Path $env:LOCALAPPDATA "culinarycode"
$Tasks = "culinarycode-api", "culinarycode-ui"
$Rule = "culinaryCode UI"

function Exec { & $args[0] $args[1..($args.Count - 1)]; if ($LASTEXITCODE) { throw "failed: $args" } }

# Called by the scheduled tasks: keep the PC awake, run the service, restart it if it exits.
if ($Action -eq "run") {
  $ErrorActionPreference = "Continue"  # else PowerShell 5 aborts on the first stderr line
  $Log = Join-Path $Logs "$Name.log"
  Add-Type -Namespace W -Name P -MemberDefinition '[DllImport("kernel32.dll")] public static extern uint SetThreadExecutionState(uint f);'
  [W.P]::SetThreadExecutionState(0x80000001) | Out-Null  # ES_CONTINUOUS | ES_SYSTEM_REQUIRED
  $node = (Get-Command node).Source
  while ($true) {
    if ($Name -eq "api") {
      $env:PORT = $ApiPort; $env:SERVER_ADDRESS = "127.0.0.1"
      $env:APP_FRONTEND_URL = $Url; $env:APP_CORS_ALLOWED_ORIGINS = $Url
      $jar = Get-ChildItem "$ApiDir\build\libs\*.jar" | Where-Object Name -notlike "*plain*" | Select-Object -First 1
      Set-Location $ApiDir; & java -jar $jar.FullName *>> $Log
    } else {
      $env:NEXT_DIST_DIR = ".next-home"; $env:API_ORIGIN = "http://127.0.0.1:$ApiPort"
      Set-Location $UiDir; & $node "node_modules\next\dist\bin\next" start -H 0.0.0.0 -p $UiPort *>> $Log
    }
    Start-Sleep 5
  }
}

$isAdmin = ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole("Administrators")
foreach ($t in $Tasks) {
  if (Get-ScheduledTask $t -ErrorAction SilentlyContinue) { Stop-ScheduledTask $t; Unregister-ScheduledTask $t -Confirm:$false }
}
# Stopping a task leaves its java/node child running; free the ports.
Get-NetTCPConnection -LocalPort $UiPort, $ApiPort -State Listen -ErrorAction SilentlyContinue |
  ForEach-Object { Stop-Process -Id $_.OwningProcess -Force -ErrorAction SilentlyContinue }

if ($Action -eq "uninstall") {
  if ($isAdmin) { Remove-NetFirewallRule -DisplayName $Rule -ErrorAction SilentlyContinue }
  "culinaryCode services removed. The Postgres container and its data are untouched."
  exit
}

Set-Location $ApiDir
Exec docker compose up -d
Exec .\gradlew.bat --quiet bootJar -x test
Set-Location $UiDir
if (-not (Test-Path node_modules)) { Exec npm ci }
$env:NEXT_DIST_DIR = ".next-home"; $env:API_ORIGIN = "http://127.0.0.1:$ApiPort"
Exec node node_modules\next\dist\bin\next build

New-Item -ItemType Directory -Force $Logs | Out-Null
$settings = New-ScheduledTaskSettingsSet -ExecutionTimeLimit 0 -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries `
  -RestartCount 999 -RestartInterval (New-TimeSpan -Minutes 1)
foreach ($n in "api", "ui") {
  $action = New-ScheduledTaskAction powershell.exe `
    "-NoProfile -WindowStyle Hidden -ExecutionPolicy Bypass -File `"$PSCommandPath`" run $n"
  Register-ScheduledTask "culinarycode-$n" -Action $action -Settings $settings `
    -Trigger (New-ScheduledTaskTrigger -AtLogOn -User $env:USERNAME) | Out-Null
  Start-ScheduledTask "culinarycode-$n"
}

if ($isAdmin) {
  Remove-NetFirewallRule -DisplayName $Rule -ErrorAction SilentlyContinue
  New-NetFirewallRule -DisplayName $Rule -Direction Inbound -Protocol TCP -LocalPort $UiPort -Profile Private | Out-Null
} else {
  "Not elevated: allow port $UiPort yourself, or re-run from an admin PowerShell."
}

"culinaryCode is running."
"  Open:  $Url"
"  Logs:  Get-Content -Wait $Logs\api.log  (or ui.log)"
