# Offline APK builder. Requires JDK 17, Android SDK platform 34, build-tools 34.0.0, Node 18+.
[CmdletBinding()]
param(
    [string]$Sdk=$env:ANDROID_HOME,
    [string]$Jdk=$env:JAVA_HOME,
    [string]$Output=(Join-Path $PSScriptRoot 'Zhifan.apk'),
    [string]$KeyDir=(Join-Path $PSScriptRoot '.local-signing'),
    [string]$Course=''
)
$ErrorActionPreference='Stop'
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
$buildArgs=@((Join-Path $root 'scripts/build.mjs'))
if ($Course) { $buildArgs+=$Course }
Invoke-StudyBuildTool 'node' $buildArgs
New-Item -ItemType Directory -Path $stage | Out-Null
Push-Location -LiteralPath $stage
try {
    New-Item -ItemType Directory -Path 'classes','dex','assets','assets/study' | Out-Null
    Copy-Item -LiteralPath (Join-Path $main 'AndroidManifest.xml') -Destination .
    Copy-Item -LiteralPath (Join-Path $main 'res') -Destination . -Recurse
    Copy-Item -LiteralPath (Join-Path $main 'java/cn/zhifan/recall/StudyActivity.java') -Destination .
    Get-ChildItem -File -LiteralPath (Join-Path $root 'dist') |
        Where-Object {$_.Name -match '^[a-zA-Z0-9_-]+\.(html|css|js|png|svg|jpg)$'} |
        ForEach-Object { Copy-Item -LiteralPath $_.FullName -Destination 'assets/study' }
    Invoke-StudyBuildTool "$bt/aapt2.exe" @('compile','--dir','res','-o','res.zip')
    Invoke-StudyBuildTool "$bt/aapt2.exe" @('link','-I',$platform,'--manifest','AndroidManifest.xml','-o','unsigned.apk','res.zip')
    Invoke-StudyBuildTool "$java/javac.exe" @('-source','8','-target','8','-encoding','UTF-8','-bootclasspath',"$bt/core-lambda-stubs.jar;$platform",'-d','classes','StudyActivity.java')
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
    if($LASTEXITCODE -ne 0 -or $entries -cnotcontains 'assets/study/index.html' -or ($entries -match '\\')){
        throw 'Invalid APK asset paths. Check jar entries before installing.'
    }
    foreach($asset in Get-ChildItem -File -LiteralPath 'assets/study'){
        if($entries -cnotcontains ('assets/study/'+$asset.Name)){throw "Missing asset $($asset.Name)"}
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
