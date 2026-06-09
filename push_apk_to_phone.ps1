$src = 'D:\Desktop\workspace\ble\SimpleBluetoothLeTerminal\app\build\outputs\apk\debug\app-debug.apk'
$name = 'RGB灯控.apk'
if (!(Test-Path $src)) { exit 1 }

$sh = New-Object -ComObject Shell.Application
$pc = $sh.NameSpace(17)

function find($ns,$n){foreach($i in $ns.Items()){if($i.Name -eq $n){return $i}} return $null}

$d=find $pc 'Redmi K70 Ultra'; if(!$d){exit 2}
$s=find $d.GetFolder '内部存储设备'; if(!$s){exit 3}
$f=find $s.GetFolder '安装包'; if(!$f){exit 4}
$t=$f.GetFolder

$old=$t.ParseName($name); if($old){try{$old.InvokeVerb('delete')}catch{};sleep 1}

$sn=$sh.NameSpace((Split-Path $src -Parent))
$si=$sn.ParseName((Split-Path $src -Leaf))
$t.CopyHere($si,16)

$ok=0; for($i=0;$i -lt 80;$i++){sleep -Mill 500; if($t.ParseName($name)){$ok=1;break}}
if($ok){Write-Host 'OK'}else{Write-Host 'PENDING'}
