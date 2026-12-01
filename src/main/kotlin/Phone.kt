import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

import androidx.compose.foundation.clickable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp


import kotlinx.coroutines.*
import java.io.File
import java.nio.file.Files

private data class PhonePhoto(val token:String,val name:String,val device:String,val folder:String)
private fun phoneProcess(script:File,vararg args:String)=ProcessBuilder(listOf("powershell.exe","-NoProfile","-NonInteractive","-STA","-ExecutionPolicy","Bypass","-File",script.path)+args).redirectErrorStream(true).start()

private fun thumbnailFile(dir:File,photo:PhonePhoto):File {
    val key=java.security.MessageDigest.getInstance("SHA-256").digest(photo.token.toByteArray()).joinToString(""){"%02x".format(it)}
    return File(dir,"thumb-$key.jpg")
}

private fun phoneThumb(thumb:File,script:File,photo:PhonePhoto): ImageBitmap {
    val dir=thumb.parentFile
    if(!thumb.isFile){
        val temp=Files.createTempDirectory(dir.toPath(),"preview-").toFile()
        try {
            val process=phoneProcess(script,"copy",photo.token,temp.path)
            val log=process.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText().trim() }
            check(process.waitFor()==0){log}
            val jpg=File(temp,"scaled.jpg")
            runPython(listOf(File(dir,"preview.py").path,File(log).path,jpg.path,"400"))
            Files.move(jpg.toPath(),thumb.toPath())
        } finally {temp.deleteRecursively()}
    }
    return preview(thumb)
}

@Composable fun PhoneImport(session:Session, enabled:Boolean, onImport:(File)->Unit) {
    var open by remember { mutableStateOf(false) }
    var deviceSet by remember { mutableStateOf("") }
    var wide by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf("正在检测手机…") }
    var photos by remember { mutableStateOf(emptyList<PhonePhoto>()) }
    var selected by remember { mutableStateOf<PhonePhoto?>(null) }
    var copying by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf("") }
    val scope=rememberCoroutineScope()
    val thumbnailQueue=remember { Mutex() }
    val script=remember { File(session.dir,"phone.ps1").apply { writeBytes(Session::class.java.getResourceAsStream("/phone.ps1")!!.use { it.readBytes() }) } }
    DisposableEffect(revision){
        val process=phoneProcess(script,if(wide) "wide" else "watch")
        val watcher=scope.launch(Dispatchers.IO){
            val found=mutableListOf<PhonePhoto>()
            var count=0
            try {
                process.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                    for(line in lines){
                        val parts=line.split('\t')
                        when(parts.first()){
                            "BEGIN"->{found.clear();count=parts[1].toInt(); withContext(scope.coroutineContext.minusKey(Job)){val ids=parts.getOrNull(2).orEmpty();if(ids!=deviceSet || count==0){photos=emptyList();selected=null};deviceSet=ids;message=if(count>0)"正在查找手机 DNG…" else "请连接并解锁手机，安卓选文件传输，iPhone 选信任"}}
                            "FILE"->found.add(PhonePhoto(parts[1],parts[2],parts[3],parts[4]))
                            "FOLDER"->{
                                val folder=parts[1]
                                val current=found.filter { it.folder==folder }
                                withContext(scope.coroutineContext.minusKey(Job)){
                                    photos=(photos.filterNot { it.folder==folder }+current).sortedByDescending { it.name }
                                    if(selected !in photos)selected=null
                                    message="正在检查其他目录 · 当前 ${photos.size} 张"
                                }
                            }
                            "END"->withContext(scope.coroutineContext.minusKey(Job)){photos=found.sortedByDescending { it.name };if(selected !in photos)selected=null;message=when { photos.isNotEmpty()->if(wide) "扩展查找完成 · ${photos.size} 张 DNG" else "找到 ${photos.size} 张 DNG · 照片不全可点扩展查找"; count>0->"未找到 DNG，请解锁手机或刷新列表";else->"请连接并解锁手机，安卓选文件传输，iPhone 选信任" }}
                            "ERROR"->withContext(scope.coroutineContext.minusKey(Job)){message=line.substringAfter('\t')}
                        }
                    }
                }
                if(isActive) withContext(scope.coroutineContext.minusKey(Job)){message="手机检测已结束，请刷新重试"}
            } catch(e:Exception){if(isActive) withContext(scope.coroutineContext.minusKey(Job)){message=e.message ?: "读取手机失败"}}
        }
        onDispose {watcher.cancel();process.destroyForcibly()}
    }
    Action(if(photos.isEmpty()) "从手机导入" else "手机 DNG · ${photos.size}",enabled){open=true}
    if(open) StudioDialog("从手机导入",760.dp,620.dp,{if(!copying)open=false}){
        // Keep decoded previews when LazyVerticalGrid disposes off-screen cards.
        // 96 previews at 400 x 400 RGBA occupy at most about 59 MiB.
        val decoded=remember { object:LinkedHashMap<String,ImageBitmap>(128,0.75f,true){
            override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,ImageBitmap>?)=size>96
        } }
        LaunchedEffect(photos){decoded.keys.retainAll(photos.map { it.token }.toSet())}
        Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(10.dp)){

            Label(if(copying)"正在复制选中的原片…" else failure.ifEmpty { message },14,subtle)
            LazyVerticalGrid(columns=GridCells.Adaptive(175.dp),modifier=Modifier.weight(1f),horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                items(photos,key={it.token}){photo->
                    var bitmap by remember(photo.token){mutableStateOf(decoded[photo.token])}
                    var error by remember(photo.token){mutableStateOf(false)}
                    LaunchedEffect(photo.token,revision){
                        if(bitmap!=null) return@LaunchedEffect
                        error=false
                        try {
                            val thumb=thumbnailFile(session.dir,photo)
                            val cached=withContext(Dispatchers.IO){if(thumb.isFile) preview(thumb) else null}
                            val image=cached ?: thumbnailQueue.withLock {
                                withContext(Dispatchers.IO){phoneThumb(thumb,script,photo)}
                            }
                            decoded[photo.token]=image
                            bitmap=image
                        }
                        catch(e:CancellationException){throw e}
                        catch(e:Exception){error=true}
                    }
                    val isSelected=selected==photo
                    Column(Modifier.clip(RoundedCornerShape(12.dp)).background(paper).border(if(isSelected) 3.dp else 1.dp,if(isSelected) jade else mist,RoundedCornerShape(12.dp)).clickable(enabled=!copying){selected=photo}.padding(5.dp)){
                        Box(Modifier.fillMaxWidth().height(144.dp).clip(RoundedCornerShape(9.dp)).background(dark),contentAlignment=Alignment.Center){
                            val img=bitmap
                            if(img!=null) Image(img,photo.name,Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
                            else Label(if(error)"缩略图不可用" else "正在读取预览…",12,Color.White)
                        }
                        Label(photo.name,13,ink,isSelected,Modifier.padding(5.dp))
                    }
                }
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp,Alignment.End)){
                Action("刷新",!copying){failure="";wide=false;revision++}
                Action("扩展查找",!copying){failure="";wide=true;revision++}
                Action("导入并打开",enabled && !copying && selected!=null,true){
                    val photo=selected!!
                    copying=true;failure=""
                    scope.launch {
                        try {
                            val local=withContext(Dispatchers.IO){
                                val root=phoneImports
                                Files.createDirectories(root)
                                val dir=Files.createTempDirectory(root,"DNG-").toFile()
                                val p=phoneProcess(script,"copy",photo.token,dir.path)
                                val output=p.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText().trim() }
                                check(p.waitFor()==0){output}
                                File(output).also {check(it.isFile){"手机文件复制未完成"}}
                            }
                            open=false;onImport(local)
                        } catch(e:Exception){failure=e.message ?: "导入失败"} finally {copying=false}
                    }
                }
            }
        }
    }
}







