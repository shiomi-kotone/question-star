# Starts the project's own MySQL on port 3307. The system MySQL57 service is not touched.
$root = 'E:\wenqu-mysql'
$mysqld = Join-Path $root 'mysql-26.10.0-winx64\bin\mysqld.exe'

function Test-Listening {
    $null -ne (Get-NetTCPConnection -State Listen -LocalPort 3307 -ErrorAction SilentlyContinue)
}

if (Test-Listening) {
    Write-Host 'MySQL is already running on port 3307.'
    exit 0
}

Start-Process -FilePath $mysqld -ArgumentList "--defaults-file=$root\my.ini" -WindowStyle Hidden

for ($i = 0; $i -lt 60; $i++) {
    Start-Sleep -Seconds 1
    if (Test-Listening) {
        Write-Host 'MySQL started on port 3307.'
        exit 0
    }
}

Write-Error "MySQL did not start in 60 seconds. See $root\mysqld.err"
exit 1
