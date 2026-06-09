$ErrorActionPreference = 'Stop'
$src = 'D:\Desktop\workspace\ble\SimpleBluetoothLeTerminal\app\build\outputs\apk\debug\app-debug.apk'
$dstName = 'RGB灯控.apk'
if (!(Test-Path $src)) { Write-Host "APK not found: $src"; exit 1 }

# 方法：把 APK 用 explorer copy 命令推过去
# MTP 设备路径格式: <GUID>\内部存储设备\安装包

$sh = New-Object -ComObject Shell.Application
# 遍历此电脑下所有设备
$pc = $sh.NameSpace(17)
Write-Host "此电脑下的设备:"
foreach ($item in $pc.Items()) {
    Write-Host "  [$($item.Name)]  type=$($item.Type)"
    # 检查设备里是否有 安装包 文件夹
    $devFolder = $item.GetFolder
    foreach ($storage in $devFolder.Items()) {
        Write-Host "    [$($storage.Name)]"
        $storeFolder = $storage.GetFolder
        foreach ($dir in $storeFolder.Items()) {
            if ($dir.Name -match '安装包|apk|APK') {
                Write-Host "      >>> FOUND: $($dir.Name) <<<"
                # 删旧 + 拷新
                $tgt = $dir.GetFolder
                $exist = $tgt.ParseName($dstName)
                if ($exist) { $tgt.InvokeVerb('delete'); Start-Sleep -Milliseconds 800 }
                $srcNs = $sh.NameSpace((Get-Item $src).DirectoryName)
                $srcItem = $srcNs.ParseName((Get-Item $src).Name)
                Write-Host "Copying..."
                $tgt.CopyHere($srcItem, 16)
                Start-Sleep -Milliseconds 2000
                if ($tgt.ParseName($dstName)) { Write-Host "OK: $dstName" }
                else { Write-Host "Copy may have failed" }
                exit 0
            }
        }
    }
}
Write-Host "NOT FOUND: no '安装包' directory in any device"
