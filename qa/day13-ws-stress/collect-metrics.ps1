param(
    [string]$HostIp = "100.107.61.66",
    [int]$Port = 8080,
    [string]$DocId = "DOC-7147E897B6",
    [string]$Token = "",
    [string]$DbPassword = ""
)
$base = "http://$HostIp`:$Port"
Write-Host "=== 1. Health Check ==="
curl.exe -s -i --max-time 3 "$base/api/health"
Write-Host "`n=== 2. JVM Process & Memory ==="
Get-CimInstance Win32_Process -Filter "Name = 'java.exe'" |
    Where-Object { $_.CommandLine -like "*syncdoc-backend*" } |
    ForEach-Object {
        $proc = Get-Process -Id $_.ProcessId -ErrorAction SilentlyContinue
        [PSCustomObject]@{
            Pid          = $_.ProcessId
            WorkingSetMB = [math]::Round($proc.WorkingSet64 / 1MB, 1)
            PrivateMB    = [math]::Round($proc.PrivateMemorySize64 / 1MB, 1)
            Threads      = $proc.Threads.Count
        }
    } | Format-Table -AutoSize
Write-Host "=== 3. Document Check (No /locks REST Endpoint Implemented) ==="
if ($Token) {
    curl.exe -s -i -H "Authorization: Bearer $Token" "$base/api/documents/$DocId"
} else {
    Write-Host "Pass -Token <JWT> to verify /api/documents/$DocId"
}
Write-Host "`n=== 4. MySQL syncdoc_db Connections ==="
$mysqlExe = (Get-Command mysql -ErrorAction SilentlyContinue).Source
if (-not $mysqlExe -and (Test-Path "C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe")) {
    $mysqlExe = "C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe"
}
if ($mysqlExe) {
    $pass = if ($DbPassword) { $DbPassword } elseif ($env:DB_PASSWORD) { $env:DB_PASSWORD } else { "Rahul@2004" }
    $env:MYSQL_PWD = $pass
    & $mysqlExe -u root -e "SHOW STATUS LIKE 'Threads_connected'; SELECT COUNT(*) AS docs FROM syncdoc_db.documents;"
    Remove-Item Env:MYSQL_PWD -ErrorAction SilentlyContinue
} else {
    Write-Host "mysql.exe not found; skipping DB check."
}