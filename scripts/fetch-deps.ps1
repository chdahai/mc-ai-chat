# 下载 Bukkit 插件构建所需的 Spigot API 与 Gson 到 ai-chat-paper/libs
# 用法: powershell -ExecutionPolicy Bypass -File scripts/fetch-deps.ps1

$ErrorActionPreference = 'Stop'

$root = Split-Path -Parent $PSScriptRoot
$libs = Join-Path $root 'ai-chat-paper\libs'
New-Item -ItemType Directory -Force -Path $libs | Out-Null

$base = 'https://hub.spigotmc.org/nexus/content/repositories/snapshots/org/spigotmc/spigot-api/1.21.11-R0.2-SNAPSHOT'
$metaUrl = "$base/maven-metadata.xml"

Write-Host "读取 Spigot API 版本信息..."
[xml]$meta = (Invoke-WebRequest -Uri $metaUrl -UseBasicParsing).Content
$snapshot = $meta.metadata.versioning.snapshotVersions.snapshotVersion |
    Where-Object { $_.extension -eq 'jar' -and $_.classifier -ne 'sources' -and $_.classifier -ne 'javadoc' } |
    Select-Object -First 1

if (-not $snapshot) {
    throw "未能从 $metaUrl 解析到 spigot-api jar 版本"
}

$version = $snapshot.value
Write-Host "下载 spigot-api $version ..."
curl.exe -L --retry 3 -o (Join-Path $libs 'spigot-api.jar') "$base/spigot-api-$version.jar"

Write-Host "下载 gson 2.11.0 ..."
curl.exe -L --retry 3 -o (Join-Path $libs 'gson.jar') 'https://maven.aliyun.com/repository/public/com/google/code/gson/gson/2.11.0/gson-2.11.0.jar'

Get-ChildItem $libs | ForEach-Object { Write-Host ("  {0}  {1:N1} MB" -f $_.Name, ($_.Length / 1MB)) }
Write-Host "完成，可执行 gradle build 构建插件"
