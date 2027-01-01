# Offline APK builder. Requires JDK 17, Android SDK platform 34, build-tools 34.0.0.
[CmdletBinding()]
param(
    [string]$Sdk=$env:ANDROID_HOME,
    [string]$Jdk=$env:JAVA_HOME,
    [string]$Output=(Join-Path $PSScriptRoot 'ZhifanNative.apk'),
    [string]$KeyDir=(Join-Path $PSScriptRoot '.local-signing'),
    [string]$Course='',
    [string]$CloudUrl='',
    [switch]$TestBuild,
    [switch]$Beta,
    [string]$BetaVersionName='2.3.0-beta.1',
    [int]$BetaVersionCode=44
)
$ErrorActionPreference='Stop'
if ($TestBuild -and $Beta) { throw 'Cannot combine -TestBuild and -Beta.' }
if ($TestBuild -and $CloudUrl) { throw 'Cannot combine -TestBuild and -CloudUrl.' }
$NormalizedCloudUrl = ''
if ($CloudUrl) {
    $NormalizedCloudUrl = $CloudUrl.Trim().TrimEnd('/')
    if ($NormalizedCloudUrl -notmatch '^https://[^\s?#]+$') {
        throw "Invalid -CloudUrl (must start with https:// without query/fragment): $CloudUrl"
    }
}
if (!$Sdk) { $Sdk=$env:ANDROID_SDK_ROOT }
if (!$Sdk -or !$Jdk) { throw 'Set ANDROID_HOME and JAVA_HOME first.' }
$root=Split-Path $PSScriptRoot -Parent
$bt=Join-Path $Sdk 'build-tools/34.0.0'
$platform=Join-Path $Sdk 'platforms/android-34/android.jar'
$java=Join-Path $Jdk 'bin'
$env:JAVA_HOME=$Jdk
$main=Join-Path $PSScriptRoot 'app/src/main'
$Output=[IO.Path]::GetFullPath($Output)
$KeyDir=[IO.Path]::GetFullPath($KeyDir)
$stageName='zhifan-'+[guid]::NewGuid().ToString('N')
$stage=Join-Path ([IO.Path]::GetTempPath()) $stageName
function Invoke-StudyBuildTool {
    param([string]$Tool, [string[]]$Arguments)
    & $Tool @Arguments
    if ($LASTEXITCODE -ne 0) {throw "$Tool failed ($LASTEXITCODE)"}
}
if (!(Test-Path -LiteralPath $platform)) {throw "Missing $platform"}
if (!$Course) {
    $Course = Join-Path $root 'content/example.json'
}
$Course=(Resolve-Path -LiteralPath $Course).Path
$bank=Get-Content -Raw -Encoding UTF8 -LiteralPath $Course | ConvertFrom-Json
if(!$bank.id -or !$bank.title -or !$bank.topics -or !($bank.cards -or $bank.quiz)) { throw 'Invalid course' }
New-Item -ItemType Directory -Path $stage | Out-Null
Push-Location -LiteralPath $stage
try {
    New-Item -ItemType Directory -Path 'classes','dex','assets','assets/photos' | Out-Null
    $manifest=(Get-Content -Raw -Encoding UTF8 -LiteralPath (Join-Path $main 'AndroidManifest.xml')).Replace('<manifest ','<manifest package="cn.zhifan.nativeapp" ')
    [IO.File]::WriteAllText((Join-Path $stage 'AndroidManifest.xml'),$manifest,[Text.UTF8Encoding]::new($false))
    Copy-Item -LiteralPath (Join-Path $main 'res') -Destination . -Recurse
    Get-ChildItem -LiteralPath (Join-Path $main 'java') -File -Filter '*.java' -Recurse | ForEach-Object {Copy-Item -LiteralPath $_.FullName -Destination .}
    if ($NormalizedCloudUrl) {
        $authFile = Join-Path $stage 'AuthStore.java'
        $authSrc = Get-Content -Raw -Encoding UTF8 -LiteralPath $authFile
        $escapedUrl = $NormalizedCloudUrl.Replace('\', '\\').Replace('"', '\"')
        $marker = 'static final String DEFAULT_BASE_URL = "";'
        if (!$authSrc.Contains($marker)) {
            throw 'AuthStore.java DEFAULT_BASE_URL marker not found for -CloudUrl injection.'
        }
        $authSrc = $authSrc.Replace($marker, "static final String DEFAULT_BASE_URL = `"$escapedUrl`";")
        [IO.File]::WriteAllText($authFile, $authSrc, [Text.UTF8Encoding]::new($false))
    }
    if($TestBuild) {
        Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'tests/device') -File -Filter '*.java' | ForEach-Object {Copy-Item -LiteralPath $_.FullName -Destination .}
        $manifest=(Get-Content -Raw -Encoding UTF8 -LiteralPath AndroidManifest.xml).Replace('package="cn.zhifan.nativeapp"','package="cn.zhifan.nativeapp.tests"').Replace('".MainActivity"','"cn.zhifan.nativeapp.MainActivity"').Replace('android.intent.category.LAUNCHER','cn.zhifan.nativeapp.TEST').Replace('android:exported="true"','android:exported="false"').Replace('</manifest>','<instrumentation android:name="cn.zhifan.nativeapp.Verify" android:targetPackage="cn.zhifan.nativeapp.tests"/></manifest>')
        [IO.File]::WriteAllText((Join-Path $stage 'AndroidManifest.xml'),$manifest,[Text.UTF8Encoding]::new($false))
    }
    if($Beta) {
        $manifest=(Get-Content -Raw -Encoding UTF8 -LiteralPath AndroidManifest.xml)
        $manifest=$manifest.Replace('package="cn.zhifan.nativeapp"','package="cn.zhifan.nativeapp.beta"')
        $manifest=$manifest.Replace('".MainActivity"','"cn.zhifan.nativeapp.MainActivity"')
        $manifest=$manifest.Replace('android:label="知返·原生"','android:label="知返·Beta"')
        $manifest=[regex]::Replace($manifest,'android:versionCode="\d+"',"android:versionCode=`"$BetaVersionCode`"")
        $manifest=[regex]::Replace($manifest,'android:versionName="[^"]+"',"android:versionName=`"$BetaVersionName`"")
        [IO.File]::WriteAllText((Join-Path $stage 'AndroidManifest.xml'),$manifest,[Text.UTF8Encoding]::new($false))
    }
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'THIRD_PARTY_NOTICES.txt') -Destination assets
    $sources=@(Get-ChildItem -File -Filter '*.java' | Select-Object -ExpandProperty Name)
    Copy-Item -LiteralPath $Course -Destination 'assets/course.json'
    if($bank.photoSet -eq 'photos'){
        $photoDir=Join-Path (Split-Path $Course -Parent) 'photos'
        Get-ChildItem -LiteralPath $photoDir -File -Filter 'slide_*.jpg' | ForEach-Object {Copy-Item -LiteralPath $_.FullName -Destination 'assets/photos'}
    }
    $prompt=Join-Path $root 'content/知返通用制题提示词.txt'
    Copy-Item -LiteralPath $prompt -Destination 'assets/prompt.txt'
    Copy-Item -LiteralPath (Join-Path $root 'content/题库模板.json') -Destination 'assets/template.json'
    Invoke-StudyBuildTool "$bt/aapt2.exe" @('compile','--dir','res','-o','res.zip')
    Invoke-StudyBuildTool "$bt/aapt2.exe" @('link','-I',$platform,'--manifest','AndroidManifest.xml','-o','unsigned.apk','res.zip')
    Invoke-StudyBuildTool "$java/javac.exe" (@('-source','8','-target','8','-encoding','UTF-8','-bootclasspath',"$bt/core-lambda-stubs.jar;$platform",'-d','classes')+$sources)
    Invoke-StudyBuildTool "$java/jar.exe" @('cf','code.jar','-C','classes','.')
    Invoke-StudyBuildTool "$java/java.exe" @('-cp',"$bt/lib/d8.jar",'com.android.tools.r8.D8','--release','--min-api','26','--lib',$platform,'--output','dex','code.jar')
    # Windows aapt2 -A can embed backslashes in nested asset names. jar writes ZIP paths with '/'.
    Invoke-StudyBuildTool "$java/jar.exe" @('uf','unsigned.apk','-C','dex','classes.dex','-C','.','assets')
    Invoke-StudyBuildTool "$bt/zipalign.exe" @('-f','4','unsigned.apk','aligned.apk')
    $keystore=Join-Path $KeyDir 'zhifan.p12'
    $password=Join-Path $KeyDir 'store.pass'
    if(!(Test-Path -LiteralPath $KeyDir)){New-Item -ItemType Directory -Path $KeyDir | Out-Null}
    if(!(Test-Path -LiteralPath $keystore)){
        if (Test-Path -LiteralPath $password){throw 'Incomplete signing directory. Restore the key, or pass a fresh -KeyDir.'}
        $bytes=New-Object byte[] 32
        $rng=[Security.Cryptography.RandomNumberGenerator]::Create()
        $rng.GetBytes($bytes)
        $rng.Dispose()
        [IO.File]::WriteAllText($password,[Convert]::ToBase64String($bytes),[Text.Encoding]::ASCII)
        Invoke-StudyBuildTool "$java/keytool.exe" @('-genkeypair','-storetype','PKCS12','-keystore',$keystore,'-storepass:file',$password,'-alias','study','-keyalg','RSA','-keysize','3072','-validity','10000','-dname','CN=Zhifan Personal Study')
    }
    if(!(Test-Path -LiteralPath $password)){throw 'Signing password missing.'}
    $signer=@('-jar',"$bt/lib/apksigner.jar")
    Invoke-StudyBuildTool "$java/java.exe" ($signer+@('sign','--ks',$keystore,'--ks-key-alias','study','--ks-pass',"file:$password",'--v4-signing-enabled','false','--out','final.apk','aligned.apk'))
    Invoke-StudyBuildTool "$java/java.exe" ($signer+@('verify','--verbose','final.apk'))
    Invoke-StudyBuildTool "$bt/zipalign.exe" @('-c','4','final.apk')
    # Compare actual entry names as read by Java, not Windows-normalized filesystem paths.
    $entries=@(& "$java/jar.exe" tf final.apk)
    if(($entries -match '\.(html|js|css)$') -or $LASTEXITCODE -ne 0 -or $entries -cnotcontains 'assets/course.json' -or ($entries -match '\\')){
        throw 'Invalid APK asset paths. Check jar entries before installing.'
    }
    foreach($asset in Get-ChildItem -File -LiteralPath 'assets/photos'){
        if($entries -cnotcontains ('assets/photos/'+$asset.Name)){throw "Missing asset $($asset.Name)"}
    }
    Copy-Item -LiteralPath 'final.apk' -Destination $Output -Force
    Write-Output "Ready: $Output"
} finally {
    Pop-Location
    $resolved=(Resolve-Path -LiteralPath $stage).Path
    $expected=[IO.Path]::GetFullPath((Join-Path ([IO.Path]::GetTempPath()) $stageName))
    if ($resolved -eq $expected -and $stageName -match '^zhifan-[a-f0-9]{32}$' -and
            !((Get-Item -LiteralPath $resolved).Attributes -band [IO.FileAttributes]::ReparsePoint)) {
        Remove-Item -LiteralPath $resolved -Recurse -Force
    }
}
