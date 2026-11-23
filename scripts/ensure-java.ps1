# Ripple — Java 17+ 를 찾고, 없으면 사용자 폴더에 자동으로 받아 둔다 (관리자 권한·시스템 변경 없음).
# 찾은 java.exe 경로를 -Out 파일에 쓴다. 순서: RIPPLE_JAVA → 받아 둔 JDK → JAVA_HOME → PATH 의 java → 자동 다운로드(Temurin 17 JDK) → winget
param([string]$Out = "$env:TEMP\ripple-java.txt")
$ErrorActionPreference = 'Stop'
$home17 = Join-Path $env:LOCALAPPDATA 'ripple\jdk17'

function Major([string]$exe) {
    $ErrorActionPreference = 'Continue'   # java -version 은 stderr 로 출력 — PS5 에서 Stop 이면 예외가 됨
    try {
        $v = (& $exe -version 2>&1 | Out-String)
        if ($v -match 'version "(\d+)(\.(\d+))?') { $m = [int]$Matches[1]; if ($m -eq 1) { $m = [int]$Matches[3] }; return $m }
    } catch { }
    return 0
}
function Use([string]$exe, [string]$why) {
    # 한글 경로도 그대로 — BOM 없는 UTF-8 (bat 은 chcp 65001 상태에서 읽음)
    [IO.File]::WriteAllText($Out, $exe, (New-Object Text.UTF8Encoding $false))
    Write-Host "  [Java] $why → $exe"
    exit 0
}

$cands = @()
if ($env:RIPPLE_JAVA) { $cands += ,@($env:RIPPLE_JAVA, '환경변수 RIPPLE_JAVA') }
# 실행 묶음에 들어 있는 Java (scripts\build-runtime.bat 로 만든 runtime 폴더) — 있으면 설치 없이 바로 씀
$cands += ,@((Join-Path (Split-Path $PSScriptRoot -Parent) 'runtime\bin\java.exe'), '실행 묶음에 든 Java')
$cands += ,@((Join-Path $home17 'bin\java.exe'), '리플용 JDK')
if ($env:JAVA_HOME) { $cands += ,@((Join-Path $env:JAVA_HOME 'bin\java.exe'), 'JAVA_HOME') }
$onPath = Get-Command java.exe -ErrorAction SilentlyContinue
if ($onPath) { $cands += ,@($onPath.Source, 'PATH') }
foreach ($c in $cands) {
    if ((Test-Path $c[0]) -and ((Major $c[0]) -ge 17)) { Use $c[0] $c[1] }
}

Write-Host "  [Java] Java 17 이상이 없어 자동으로 준비합니다 (처음 한 번, 약 190MB · 1~3분)"
Write-Host "         설치 위치: $home17  (관리자 권한 불필요, 지우면 다시 받음)"
$arch = if ($env:PROCESSOR_ARCHITECTURE -eq 'ARM64') { 'aarch64' } else { 'x64' }
$url = "https://api.adoptium.net/v3/binary/latest/17/ga/windows/$arch/jdk/hotspot/normal/eclipse"
$zip = Join-Path $env:TEMP 'ripple-jdk17.zip'
$tmp = Join-Path $env:TEMP 'ripple-jdk17-unzip'
try {
    $curl = Get-Command curl.exe -ErrorAction SilentlyContinue
    if ($curl) {
        & $curl.Source -L --fail --progress-bar -o $zip $url
        if ($LASTEXITCODE -ne 0) { throw "다운로드 실패 (curl $LASTEXITCODE)" }
    } else {
        $ProgressPreference = 'SilentlyContinue'
        Invoke-WebRequest -Uri $url -OutFile $zip -UseBasicParsing
    }
    Write-Host "  [Java] 압축 푸는 중…"
    if (Test-Path $tmp) { Remove-Item $tmp -Recurse -Force }
    Expand-Archive -Path $zip -DestinationPath $tmp -Force
    $root = Get-ChildItem $tmp -Directory | Select-Object -First 1
    New-Item -ItemType Directory -Force -Path (Split-Path $home17) | Out-Null
    if (Test-Path $home17) { Remove-Item $home17 -Recurse -Force }
    Move-Item $root.FullName $home17
    Remove-Item $zip, $tmp -Recurse -Force -ErrorAction SilentlyContinue
    $exe = Join-Path $home17 'bin\java.exe'
    if ((Major $exe) -ge 17) { Use $exe '자동 설치 완료' }
    throw "받은 JDK 를 실행할 수 없습니다"
} catch {
    Write-Host "  [Java] 자동 다운로드 실패: $($_.Exception.Message)"
}

$winget = Get-Command winget.exe -ErrorAction SilentlyContinue
if ($winget) {
    Write-Host "  [Java] winget 으로 설치를 시도합니다 (확인 창이 뜨면 '예')"
    $ErrorActionPreference = 'Continue'
    & $winget.Source install -e --id EclipseAdoptium.Temurin.17.JDK --silent --accept-package-agreements --accept-source-agreements
    $found = Get-ChildItem 'C:\Program Files\Eclipse Adoptium' -Directory -Filter 'jdk-17*' -ErrorAction SilentlyContinue | Select-Object -Last 1
    if ($found -and ((Major (Join-Path $found.FullName 'bin\java.exe')) -ge 17)) { Use (Join-Path $found.FullName 'bin\java.exe') 'winget 설치 완료' }
}

Write-Host ""
Write-Host "  [오류] Java 를 자동으로 준비하지 못했습니다 (회사 네트워크가 다운로드를 막았을 수 있어요)."
Write-Host "         https://adoptium.net 에서 Temurin 17 JDK(.msi)를 설치한 뒤 다시 실행하거나,"
Write-Host "         이미 받은 JDK 가 있으면 환경변수 RIPPLE_JAVA 에 java.exe 경로를 넣어 주세요."
exit 1
