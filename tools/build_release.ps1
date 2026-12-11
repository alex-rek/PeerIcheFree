param([switch]$SkipChecks, [switch]$Debug, [string]$SigningDirectory)
$ErrorActionPreference='Stop'
$repoRoot=Split-Path $PSScriptRoot -Parent
if (!$SigningDirectory) { $SigningDirectory=Join-Path (Split-Path $repoRoot -Parent) 'PeerIcheFree-signing' }
$keyFile=Join-Path $SigningDirectory 'peerichefree-release.jks'
$passwordFile=Join-Path $SigningDirectory 'password.dpapi'
if (!(Test-Path -LiteralPath $keyFile) -or !(Test-Path -LiteralPath $passwordFile)) { throw 'PeerIcheFree signing files are missing' }
if (!$env:JAVA_HOME) { $env:JAVA_HOME='C:/Program Files/Android/Android Studio/jbr' }
$secret=(Get-Content -LiteralPath $passwordFile -Raw).Trim() | ConvertTo-SecureString
$ptr=[Runtime.InteropServices.Marshal]::SecureStringToBSTR($secret)
$names=@('PEERICHEFREE_KEYSTORE','PEERICHEFREE_STORE_PASSWORD','PEERICHEFREE_KEY_PASSWORD')
$prior=@{}
foreach ($name in $names) { $prior[$name]=[Environment]::GetEnvironmentVariable($name,'Process') }
try {
    $env:PEERICHEFREE_KEYSTORE=$keyFile
    $env:PEERICHEFREE_STORE_PASSWORD=[Runtime.InteropServices.Marshal]::PtrToStringBSTR($ptr)
    $env:PEERICHEFREE_KEY_PASSWORD=$env:PEERICHEFREE_STORE_PASSWORD
    Push-Location $repoRoot
    try {
        $variant=if ($Debug) { 'debug' } else { 'release' }
        [string[]]$tasks=@(if ($Debug) { ':app:assembleDebug' } else { ':app:assembleRelease' })
        if (!$SkipChecks) { $tasks+=@(':app:testDebugUnitTest',':translation-core:testDebugUnitTest',':app:lintDebug') }
        & ./gradlew.bat @tasks --console=plain
        if ($LASTEXITCODE -ne 0) { throw 'Release build failed' }
        $metadata=Get-Content "app/build/outputs/apk/$variant/output-metadata.json" -Raw | ConvertFrom-Json
        $version=$metadata.elements[0].versionName
        $source=Join-Path "app/build/outputs/apk/$variant" $metadata.elements[0].outputFile
        New-Item -ItemType Directory -Path artifacts -Force | Out-Null
        $suffix=if ($Debug) { '-debug' } else { '' }
        $target="artifacts/PeerIcheFree-$version$suffix.apk"
        $sdk=if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { Join-Path $env:LOCALAPPDATA 'Android/Sdk' }
        $signer=Join-Path $sdk 'build-tools/36.0.0/apksigner.bat'
        & $signer sign --ks $keyFile --ks-key-alias peerichefree-release --ks-pass env:PEERICHEFREE_STORE_PASSWORD --key-pass env:PEERICHEFREE_KEY_PASSWORD --lineage signing/debug-to-release.lineage --rotation-min-sdk-version 28 --v1-signing-enabled false --v2-signing-enabled false --v3-signing-enabled true --out $target $source
        if ($LASTEXITCODE -ne 0) { throw 'Lineage signing failed' }
        & $signer verify --verbose --print-certs $target
        if ($LASTEXITCODE -ne 0) { throw 'Signature verification failed' }
        $hash=(Get-FileHash -Algorithm SHA256 -LiteralPath $target).Hash.ToLowerInvariant()
        "$hash  $(Split-Path $target -Leaf)" | Set-Content -LiteralPath "$target.sha256" -Encoding ascii
        Write-Output "Signed release: $target"
    } finally { Pop-Location }
} finally {
    [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($ptr)
    foreach ($name in $names) { [Environment]::SetEnvironmentVariable($name,$prior[$name],'Process') }
}
