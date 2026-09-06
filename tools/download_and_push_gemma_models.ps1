param(
    [string] $HfToken = $env:HF_TOKEN,
    [string] $PackageName = "com.recallos"
)

$ErrorActionPreference = "Stop"

if ([string]::IsNullOrWhiteSpace($HfToken)) {
    throw "Set HF_TOKEN to a Hugging Face token that has accepted both Gemma licenses, then rerun this script."
}

$repoRoot = Resolve-Path (Join-Path $PSScriptRoot "..")
$modelsDir = Join-Path $repoRoot "models"
$adb = Join-Path $repoRoot "android-sdk\platform-tools\adb.exe"

if (-not (Test-Path $adb)) {
    throw "adb.exe not found at $adb"
}

New-Item -ItemType Directory -Force $modelsDir | Out-Null

$models = @(
    @{
        Url = "https://huggingface.co/litert-community/Gemma3-1B-IT/resolve/main/gemma3-1b-it-int4.task"
        FileName = "gemma-3-1b-it-int4.task"
    },
    @{
        Url = "https://huggingface.co/google/gemma-3n-E2B-it-litert-lm/resolve/main/gemma-3n-E2B-it-int4.litertlm"
        FileName = "gemma-3n-E2B-it-int4.litertlm"
    }
)

foreach ($model in $models) {
    $target = Join-Path $modelsDir $model.FileName
    $targetForCurl = $target.Replace("\", "/")
    $curlConfig = Join-Path ([System.IO.Path]::GetTempPath()) ([System.Guid]::NewGuid().ToString() + ".curlrc")
    try {
        @(
            "fail"
            "location"
            "continue-at = ""-"""
            "retry = ""5"""
            "retry-delay = ""5"""
            "header = ""Authorization: Bearer $HfToken"""
            "output = ""$targetForCurl"""
            "url = ""$($model.Url)"""
        ) | Set-Content -LiteralPath $curlConfig -Encoding ASCII

        Write-Host "Downloading $($model.FileName)..."
        & curl.exe --config $curlConfig
        if ($LASTEXITCODE -ne 0) {
            throw "curl failed with exit code $LASTEXITCODE"
        }

        $file = Get-Item -LiteralPath $target
        if ($file.Length -lt 1MB) {
            throw "Downloaded file is unexpectedly small: $($file.FullName) ($($file.Length) bytes)"
        }
    } finally {
        Remove-Item -LiteralPath $curlConfig -Force -ErrorAction SilentlyContinue
    }
}

Write-Host "Connected devices:"
& $adb devices
if ($LASTEXITCODE -ne 0) {
    throw "adb devices failed with exit code $LASTEXITCODE"
}

& $adb shell run-as $PackageName mkdir -p files/models
if ($LASTEXITCODE -ne 0) {
    throw "Could not create app-private model directory. Confirm the debug app is installed and debuggable: $PackageName"
}

foreach ($model in $models) {
    $localPath = Join-Path $modelsDir $model.FileName
    $tmpPath = "/data/local/tmp/$($model.FileName)"
    $appPath = "files/models/$($model.FileName)"

    Write-Host "Pushing $($model.FileName) to phone..."
    & $adb push $localPath $tmpPath
    if ($LASTEXITCODE -ne 0) {
        throw "adb push failed with exit code $LASTEXITCODE"
    }

    & $adb shell run-as $PackageName cp $tmpPath $appPath
    if ($LASTEXITCODE -ne 0) {
        throw "Could not copy $($model.FileName) into app-private storage."
    }
}

Write-Host "Models are installed in /data/data/$PackageName/files/models"
