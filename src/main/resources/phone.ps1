param($Mode='watch',$Token,$Destination)
$ErrorActionPreference='Stop'
[Console]::OutputEncoding=[Text.UTF8Encoding]::new($false)
$shell=New-Object -ComObject Shell.Application
function Encode($s){[Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($s))}
function Devices {foreach($d in $shell.Namespace(17).Items()){if($d.Path -match 'usb#' -and $d.IsFolder){$d}}}
function ListFolder($folder,$parts,$remaining){
 $group=Encode (ConvertTo-Json -Compress -InputObject $parts)
 if(!$visited.Add($group)){return}
 $files=$folder.Items()
 # Some Windows MTP providers return zero items for *.dng even in a known RAW folder.
 $files.Filter(64,"*")
 foreach($item in $files){
   $filename=$item.Name
   if($filename -notlike "*.dng"){continue}
   $key=Encode (ConvertTo-Json -Compress -InputObject ($parts+@($filename)))
   [Console]::WriteLine("FILE`t${key}`t$filename`t$($device.Name)`t$group")
   $progress.Count++
 }
 [Console]::WriteLine("FOLDER`t$group")
 if($remaining -le 0){return}
 $folders=$folder.Items()
 $folders.Filter(32,"*")
 foreach($item in $folders){
   if($item.Name -notlike ".*"){ListFolder $item.GetFolder ($parts+@($item.Name)) ($remaining-1)}
 }
}
function ScanBuckets($folder,$parts){
 $folders=$folder.Items()
 $folders.Filter(32,'*')
 $buckets=@($folders | Where-Object { $_.Name -match '^(?:[0-9]{3}APPLE|(?:19|20)[0-9]{2}(?:0[1-9]|1[0-2])(?:[_-][a-z0-9_-]*)?)$' } | Sort-Object Name -Descending)
 foreach($item in $buckets){ListFolder $item.GetFolder ($parts+@($item.Name)) 2}
 return ($buckets.Count -gt 0)
}
function ScanStorage($storage,$device,$wide){
 $visited=[Collections.Generic.HashSet[string]]::new()
 $progress=@{Count=0}
 $root=$storage.GetFolder
 $parts=@($device.Path,$storage.Name)
 $dc=$root.ParseName('DCIM')
 $apple=$device.Name -match 'iPhone|iPad|Apple' -or $device.Path -match 'vid_05ac'
 $rootBuckets=$false
 if($apple -or !$dc){$rootBuckets=ScanBuckets $root $parts}
 if(!$dc){return $rootBuckets}
 $base=$parts+@($dc.Name)
 $folder=$dc.GetFolder
 if($apple){
   $null=ScanBuckets $folder $base
   if(!$wide -and $progress.Count -gt 0){return $true}
 }
 $camera=$folder.ParseName('Camera')
 if($camera){
   $raw=$camera.GetFolder.ParseName('Raw')
   if(!$raw){$raw=$camera.GetFolder.ParseName('RAW')}
   $rawParts=$base+@($camera.Name,'Raw')
   if($raw){ListFolder $raw.GetFolder ($base+@($camera.Name,$raw.Name)) 1}
   else{[Console]::WriteLine("FOLDER`t$(Encode (ConvertTo-Json -Compress -InputObject $rawParts))")}
 }
 $raw=$folder.ParseName('RAW')
 if($raw){ListFolder $raw.GetFolder ($base+@($raw.Name)) 2}
 if(!$wide -and $progress.Count -gt 0){return $true}
 if($camera){ListFolder $camera.GetFolder ($base+@($camera.Name)) 2}
 if($wide -or $progress.Count -eq 0){
   ListFolder $folder $base 3
 }
 return $true
}
if($Mode -eq 'copy'){
 $parts=ConvertFrom-Json ([Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($Token)))
 $node=Devices |Where-Object Path -eq $parts[0]|Select-Object -First 1
 for($i=1;$i -lt $parts.Count;$i++){$node=$node.GetFolder.ParseName($parts[$i]);if(!$node){throw '手机已断开或文件已移动'}}
 $size=[long]$node.ExtendedProperty('System.Size')
 if($size -le 0){throw '无法读取手机文件大小'}
 $shell.Namespace($Destination).CopyHere($node,1556)
 $target=Join-Path $Destination $node.Name
 $until=[DateTime]::UtcNow.AddMinutes(3)
 do{if((Test-Path -LiteralPath $target) -and (Get-Item -LiteralPath $target).Length -eq $size){[Console]::WriteLine($target);exit 0};Start-Sleep -Milliseconds 250}while([DateTime]::UtcNow -lt $until)
 throw '传输未完成，请重新连接手机后重试'
}
$previous=$null
while($true){
 try{
  $devices=@(Devices)
  $ids=($devices|ForEach-Object Path) -join '|'
  if($ids -ne $previous){
   [Console]::WriteLine("BEGIN`t$($devices.Count)`t$(Encode $ids)")
   $ready=$true
   foreach($device in $devices){
    $stores=@($device.GetFolder.Items())
    if(!$stores.Count){$ready=$false}
    foreach($storage in $stores){
     if(!(ScanStorage $storage $device ($Mode -eq 'wide'))){$ready=$false}
    }
   }
   [Console]::WriteLine('END')
   if($ready){$previous=$ids}
  }
 }catch{[Console]::WriteLine("ERROR`t$($_.Exception.Message)");$previous=$null}
 Start-Sleep -Seconds 6
}


