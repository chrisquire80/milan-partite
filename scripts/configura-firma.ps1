# Eseguire una sola volta su Windows con JDK 17+ e GitHub CLI.
$ErrorActionPreference = 'Stop'
$repo = 'chrisquire80/milan-partite'
if (!(Get-Command gh -ErrorAction SilentlyContinue) -or !(Get-Command keytool -ErrorAction SilentlyContinue)) {
    throw 'Installa GitHub CLI e un JDK (keytool) prima di proseguire.'
}
gh auth status
if ($LASTEXITCODE -ne 0) { throw 'Esegui gh auth login e riprova.' }
$existing = gh secret list --repo $repo --json name --jq '.[].name'
if ($LASTEXITCODE -ne 0) { throw 'Non riesco a leggere i secret del repository.' }
if ($existing -contains 'MILAN_TEST_KEYSTORE_B64' -or $existing -contains 'MILAN_TEST_KEYSTORE_PASSWORD') {
    throw 'Uno o entrambi i secret esistono gia. Non saranno sovrascritti: recupera la chiave originale se necessario.'
}
$dir = Join-Path ([Environment]::GetFolderPath('MyDocuments')) 'MilanPartiteSigning'
New-Item -ItemType Directory -Force -Path $dir | Out-Null
$key = Join-Path $dir 'milan-test.p12'
if (Test-Path $key) { throw "Esiste gia $key. Non verra sovrascritto." }
$secure = Read-Host 'Scegli una password robusta (almeno 16 caratteri) e salvala nel tuo password manager' -AsSecureString
$ptr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
try {
    $password = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($ptr)
    if ($password.Length -lt 16 -or $password -notmatch '^[!-~]+$') { throw 'Password non valida (minimo 16 caratteri ASCII, senza spazi).' }
    $env:MILAN_KEY_PASSWORD = $password
    keytool -genkeypair -storetype PKCS12 -keystore $key -storepass:env MILAN_KEY_PASSWORD -alias milan-test -keyalg RSA -keysize 3072 -validity 10000 -dname 'CN=Milan Partite Test, O=Milan Partite'
    if ($LASTEXITCODE -ne 0) { throw 'Creazione chiave non riuscita.' }
    [Convert]::ToBase64String([IO.File]::ReadAllBytes($key)) | gh secret set MILAN_TEST_KEYSTORE_B64 --repo $repo
    if ($LASTEXITCODE -ne 0) { throw 'Upload chiave non riuscito.' }
    $password | gh secret set MILAN_TEST_KEYSTORE_PASSWORD --repo $repo
    if ($LASTEXITCODE -ne 0) { throw 'Upload password non riuscito. Completa il secret della password da GitHub usando la password scelta; conserva il keystore.' }
    Write-Host "Firma configurata. Conserva una copia cifrata di $key e la password separatamente."
    gh workflow run milan-android.yml --repo $repo --ref main
    if ($LASTEXITCODE -ne 0) { Write-Warning 'Avvia manualmente il workflow Milan Android build dalla scheda Actions.' }
} finally {
    Remove-Item Env:MILAN_KEY_PASSWORD -ErrorAction SilentlyContinue
    [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($ptr)
    $password = $null
}
