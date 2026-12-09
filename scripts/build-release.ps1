# Permanent Moodify Android release build.
#
# Builds signed release APKs (gms arm64 + foss universal) sequentially
# (--max-workers=1: parallel release compiles OOM the Kotlin daemon on
# this codebase). Signing passwords are read from local.properties
# (STORE_PASSWORD / KEY_PASSWORD / KEY_ALIAS, git-ignored) into the
# process environment, because app/build.gradle.kts reads them from
# the environment only. The keystore itself lives in app/keystore/
# (git-ignored) — back it up, future signed updates require it.
#
# Usage: powershell -ExecutionPolicy Bypass -File scripts\build-release.ps1

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot

$jdk = Get-ChildItem 'C:\Program Files\Eclipse Adoptium' -Directory |
    Where-Object { $_.Name -like 'jdk-21*' } |
    Select-Object -First 1
if (-not $jdk) { throw 'Temurin JDK 21 not found under C:\Program Files\Eclipse Adoptium' }
$env:JAVA_HOME = $jdk.FullName

$propsFile = Join-Path $root 'local.properties'
if (Test-Path $propsFile) {
    foreach ($line in Get-Content $propsFile) {
        if ($line -match '^(STORE_PASSWORD|KEY_PASSWORD|KEY_ALIAS)=(.*)$') {
            [Environment]::SetEnvironmentVariable($matches[1], $matches[2].Trim(), 'Process')
        }
    }
}
if (-not $env:STORE_PASSWORD) {
    throw 'STORE_PASSWORD not set (add it to local.properties; see README release signing notes)'
}

Push-Location $root
try {
    & .\gradlew.bat --max-workers=1 `
        :app:assembleGmsMobileArm64Release `
        :app:assembleFossMobileUniversalRelease `
        --console=plain
    if ($LASTEXITCODE -ne 0) { throw "Gradle failed with exit code $LASTEXITCODE" }
} finally {
    Pop-Location
}

Get-ChildItem -Recurse (Join-Path $root 'app\build\outputs\apk') -Filter '*release.apk' |
    Select-Object FullName, @{ n = 'MB'; e = { [math]::Round($_.Length / 1MB, 1) } }
