# Stops the project's own MySQL on port 3307.
$root = 'E:\wenqu-mysql'
$mysqladmin = Join-Path $root 'mysql-26.10.0-winx64\bin\mysqladmin.exe'

& $mysqladmin "--defaults-extra-file=$root\root.cnf" shutdown
if ($LASTEXITCODE -eq 0) {
    Write-Host 'MySQL stopped.'
}
exit $LASTEXITCODE
