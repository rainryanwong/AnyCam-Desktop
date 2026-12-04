@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.key.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import kotlinx.coroutines.*
import top.yukonga.miuix.kmp.theme.*
import java.awt.Desktop
import java.awt.Dimension
import java.awt.FileDialog
import java.awt.datatransfer.DataFlavor


import androidx.compose.ui.graphics.painter.BitmapPainter
import java.io.File

import javax.swing.SwingUtilities

private enum class Comparison { NONE, GRID, PAIR }

fun main(args:Array<String>){
    if(args.firstOrNull()=="--doctor"){
        require(args.size==2){"--doctor 需要指定输出 JSON 路径"}
        kotlin.system.exitProcess(writeEnvironmentReport(File(args[1])))
    }
    studio(args)
}
private fun studio(args:Array<String>) = application {
    val session = remember { Session() }
    var busy by remember { mutableStateOf(false) }
    val bounds = remember { java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds }
    val icon = remember { BitmapPainter(javax.imageio.ImageIO.read(Session::class.java.getResource("/icon.png")).toComposeImageBitmap()) }
    var stepWithKeyboard by remember { mutableStateOf<((Int)->Boolean)?>(null) }
    Window(onPreviewKeyEvent={ event ->
        val step=when(event.key){ Key.DirectionLeft -> -1; Key.DirectionRight -> 1; else -> 0 }
        step!=0 && event.type==KeyEventType.KeyDown && stepWithKeyboard?.invoke(step)==true
    },icon=icon,onCloseRequest={ if(!busy){ session.dir.deleteRecursively(); exitApplication() } },
        title="AnyCam · RAW 显影室", state=rememberWindowState(width=minOf(1120,bounds.width).dp,height=minOf(770,bounds.height).dp)) {
        val win=window
        val scope=rememberCoroutineScope()
        var raw by remember { mutableStateOf<File?>(null) }
        var detailPhoto by remember { mutableStateOf<DetailRequest?>(null) }
        var camera by remember { mutableStateOf<ImageBitmap?>(null) }
        val results=remember { mutableStateMapOf<String,ResultImage>() }
        val filmBatch=remember { mutableStateMapOf<String,ResultImage>() }
        val lookBatch=remember { mutableStateMapOf<String,ResultImage>() }
        var preferred by remember { mutableStateOf("") }
        var pendingSave by remember { mutableStateOf<(suspend (BatchRenderer)->Unit)?>(null) }
        var saving by remember { mutableStateOf(false) }
        var comparison by remember { mutableStateOf(Comparison.NONE) }
        val library=remember { DcpLibrary() }
        var catalog by remember { mutableStateOf<List<DcpProfile>?>(null) }
        var metadata by remember { mutableStateOf<RawCamera?>(null) }
        var selected by remember { mutableStateOf<DcpProfile?>(null) }
        var manual by remember { mutableStateOf(false) }
        var picker by remember { mutableStateOf(false) }
        suspend fun profilesNow():List<DcpProfile> = catalog ?: withContext(Dispatchers.IO){library.catalog()}.also { catalog=it }
        var style by remember { mutableStateOf("m9") }
        val settings=remember { styles.keys.associateWith { id -> mutableStateMapOf<String,String>().apply { putAll(defaults(id)) } } }
        val params=settings.getValue(style)
        val result=results[style]
        var showResult by remember { mutableStateOf(false) }
        var status by remember { mutableStateOf(if(python.isFile && entry.isFile) "等待导入 DNG" else "首次使用：请将软件旁的 HANDOFF.md 交给本机 AI 配置") }
        var detail by remember { mutableStateOf("") }
        var saved by remember { mutableStateOf<File?>(null) }
        var fillingFilms by remember { mutableStateOf(false) }
        val canBrowse=!busy || fillingFilms
        var task by remember { mutableStateOf("") }
        fun job(name:String, block:suspend ()->Unit) {
            if(busy) return
            busy=true;task=name;status=name
            scope.launch {
                try { block() } catch(e:Exception) {
                    status="操作失败 · 查看详情";detail=e.message ?: e.toString()
                } finally {pendingSave=null;saving=false;fillingFilms=false;busy=false}
            }
        }
        fun load(file:File) {
            if(busy) return
            if(!file.isFile || !file.extension.equals("dng",true)) { status="请选择一张 DNG 原片";return }
            job("正在读取原片…") {
                (results.values + filmBatch.values + lookBatch.values).map { it.file }.distinct().forEach { it.delete() }; filmBatch.clear(); lookBatch.clear(); results.clear(); comparison=Comparison.NONE;camera=null;showResult=false;raw=file;metadata=null;selected=null;manual=false;saved=null;detail=""
                settings.values.forEach { options ->
                    if(options["bokeh-depth"] !in setOf("s","b","l","h")){
                        options["bokeh-depth"]="s"
                        options["bokeh"]="off"
                    }
                }
                val (detected,bitmap)=withContext(Dispatchers.IO){session.inspect(file)}
                metadata=detected;camera=bitmap
                selected=matchProfile(detected,profilesNow())
                status=if(selected!=null) "已自动匹配 · ${selected?.sourceName}" else "请手动选择 DCP，或导入对应相机的配置"
            }
        }
        var cachePrompt by remember { mutableStateOf<Pair<CachePlan,CompletableDeferred<Boolean?>>?>(null) }
        var replacePrompt by remember { mutableStateOf<Pair<File,CompletableDeferred<Boolean>>?>(null) }
        var detailOpen by remember { mutableStateOf(false) }
        fun clearCache(){
            val before=status
            job("正在检查缓存…"){
                val plan=withContext(Dispatchers.IO){inspectCache(session.dir,phoneImports)}
                val response=CompletableDeferred<Boolean?>()
                cachePrompt=plan to response
                val include=try { response.await() } finally { cachePrompt=null }
                if(include==null){status=before;return@job}
                try {
                    val (count,bytes)=withContext(Dispatchers.IO){removeCache(plan,include,session.dir)}
                    status="已清理 $count 个缓存文件 · %.1f MiB".format(bytes/1048576.0)
                } finally {
                    lookBatch.entries.removeIf { !it.value.file.exists() }
                    filmBatch.entries.removeIf { !it.value.file.exists() }
                    results.entries.removeIf { !it.value.file.exists() }
                    if(raw?.exists()==false){raw=null;camera=null;metadata=null;selected=null;manual=false}
                    if(results[style]==null){comparison=Comparison.NONE;showResult=false;detail=""}
                    else if(comparison==Comparison.GRID && !results.keys.containsAll(styles.keys)) comparison=Comparison.NONE
                }
            }
        }
        fun importDcp(){
            val dialog=FileDialog(win,"导入 DCP 或 ZIP",FileDialog.LOAD)
            dialog.isMultipleMode=true
            dialog.file="*.dcp;*.zip"
            dialog.isVisible=true
            val files=dialog.files.toList()
            dialog.dispose()
            if(files.isEmpty()) return
            job("正在导入 DCP…"){
                val report=withContext(Dispatchers.IO){library.importFiles(files)}
                val refreshed=withContext(Dispatchers.IO){library.catalog()}
                catalog=refreshed
                if(!manual) selected=metadata?.let {matchProfile(it,refreshed)}
                status="新增 ${report.added} 个配置 · 重复 ${report.duplicates} 个" +
                    (if(report.failures.isEmpty()) "" else " · 失败 ${report.failures.size} 个，请查看详情")
                detail=(listOf(status)+report.failures).joinToString("\n")
            }
        }
        fun choose() {
            val dialog=FileDialog(win,"选择一张 DNG 原片",FileDialog.LOAD)
            dialog.file="*.dng"
            raw?.parent?.let { dialog.directory=it }
            dialog.isVisible=true
            dialog.files.firstOrNull()?.let {load(it)}
            dialog.dispose()
        }
        val currentLoad by rememberUpdatedState<(File)->Unit>({load(it)})
        val canDrop by rememberUpdatedState(!busy)
        DisposableEffect(win) {
            val targets = mutableListOf<java.awt.dnd.DropTarget>()
            fun install(component: java.awt.Component) {
                if (component is java.awt.Canvas || component === win.contentPane) {
                    val copy = java.awt.dnd.DnDConstants.ACTION_COPY
                    val listener = object : java.awt.dnd.DropTargetAdapter() {
                        override fun dragEnter(e: java.awt.dnd.DropTargetDragEvent) {
                            if (canDrop && e.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) e.acceptDrag(copy) else e.rejectDrag()
                        }
                        override fun drop(e: java.awt.dnd.DropTargetDropEvent) {
                            if (!canDrop || !e.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) { e.rejectDrop(); return }
                            e.acceptDrop(copy)
                            val files = e.transferable.getTransferData(DataFlavor.javaFileListFlavor) as List<*>
                            val file = files.singleOrNull() as? File
                            e.dropComplete(file != null)
                            SwingUtilities.invokeLater { if(file != null) currentLoad(file) else status = "每次请拖入一张 DNG" }
                        }
                    }
                    targets.add(java.awt.dnd.DropTarget(component,copy,listener,true))
                }
                if (component is java.awt.Container) component.components.forEach(::install)
            }
            val timer = javax.swing.Timer(100,null)
            timer.addActionListener {
                if(win.isShowing) { install(win.contentPane); timer.stop() }
            }
            timer.start()
            onDispose { timer.stop(); targets.forEach { it.component=null } }
        }
        SideEffect { win.minimumSize = Dimension(760,480) }
        LaunchedEffect(Unit){args.firstOrNull()?.let {load(File(it))}}
        fun render(all:Boolean=false){
            val file=raw ?: return
            val lens=selected ?: return
            val queue=(if(all) styles.keys.toList() else listOf(style)).associateWith { settings.getValue(it).toMap() }
            job("正在渲染…"){
                if(all || comparison!=Comparison.PAIR) comparison=Comparison.NONE
                val fujiAll=queue["fuji"]?.get("film")=="all"
                val arriAll=queue["arri"]?.get("look")=="all"
                val useBatch=all || fujiAll || arriAll
                val worker=if(useBatch) withContext(Dispatchers.IO){session.batch(file,lens)} else null
                try {
                    suspend fun renderShot(id:String,variant:Map<String,String>,label:String,small:Boolean):ResultImage{
                        task=label;status=label
                        return try { withContext(Dispatchers.IO){worker?.shot(id,variant,small) ?: session.render(file,lens,id,variant)} }
                            catch(e:Exception){throw IllegalStateException("$label 失败：${e.message}",e)}
                    }
                    val failures=mutableListOf<String>()
                    for ((index,entry) in queue.entries.withIndex()){
                        val (id,selection)=entry
                        val variant=when{
                            id=="fuji" && fujiAll -> selection+("film" to films.first())
                            id=="arri" && arriAll -> selection+("look" to "")
                            else -> selection
                        }
                        val browsing=selection!=variant
                        val label=if(all) "渲染 ${index+1}/${queue.size} · ${styles[id]}" else "正在渲染 · ${styles[id]}"
                        val next=try { renderShot(id,variant,label,browsing) } catch(e:IllegalStateException){
                            if(!all) throw e
                            failures+=e.message.orEmpty()
                            results.remove(id)?.file?.delete()
                            val failedGroup=when(id){"fuji"->filmBatch;"arri"->lookBatch;else->null}
                            failedGroup?.values?.forEach { it.file.delete() }
                            failedGroup?.clear()
                            continue
                        }
                        val previous=results.put(id,next)
                        val group=when(id){"fuji"->filmBatch;"arri"->lookBatch;else->null}
                        if(group!=null){
                            group.values.filter { it!=previous }.forEach { it.file.delete() }
                            group.clear()
                            if(browsing) group[if(id=="fuji") films.first() else ""]=next
                        }
                        previous?.file?.delete()
                        showResult=true;saved=null;detail=next.log
                    }
                    if(all && results.isNotEmpty()) comparison=Comparison.GRID
                    val remainingFilms=ArrayDeque(if(fujiAll && "fuji" in results) films.drop(1) else emptyList())
                    val remainingLooks=ArrayDeque(if(arriAll && "arri" in results) arriLooks.keys.filter(String::isNotEmpty) else emptyList())
                    var count=0
                    preferred=""
                    fillingFilms=fujiAll || arriAll
                    while(remainingFilms.isNotEmpty() || remainingLooks.isNotEmpty()){
                        val preferFuji=when(preferred){
                            "fuji" -> count%4!=3
                            "arri" -> count%4==0
                            else -> count%2==0
                        }
                        val isFilm=remainingLooks.isEmpty() || (remainingFilms.isNotEmpty() && preferFuji)
                        val id=if(isFilm) "fuji" else "arri"
                        val key=if(isFilm) "film" else "look"
                        val code=(if(isFilm) remainingFilms else remainingLooks).removeFirst()
                        val group=if(isFilm) filmBatch else lookBatch
                        val total=if(isFilm) films.size else arriLooks.size
                        val name=if(isFilm) "富士" else "ARRI"
                        group[code]=renderShot(id,queue.getValue(id)+(key to code),"预览 · $name ${group.size+1}/$total",true)
                        count++
                        pendingSave?.let { operation ->
                            pendingSave=null
                            operation(requireNotNull(worker))
                        }
                    }
                    if(failures.isNotEmpty()) detail=failures.joinToString("\n\n")
                    status=when{
                        failures.isNotEmpty() -> "已完成 ${results.size}/${queue.size} 种风格 · 查看运行详情"
                        fillingFilms -> "风格预览已完成 · 选中后可保存全尺寸"
                        all -> "六种风格已完成 · 点一张放大"
                        else -> "渲染完成 · "+detail.substringAfter("device=").lineSequence().first().trim()
                    }
                }finally{
                    fillingFilms=false
                    try {pendingSave?.let { operation -> pendingSave=null;operation(requireNotNull(worker)) }}
                    finally {withContext(Dispatchers.IO){worker?.close()}}
                }

            }
        }
        fun viewStyle(id:String){
            val shot=results.getValue(id)
            if(style!=id) saved=null
            preferred=id;style=id;if(comparison==Comparison.GRID) comparison=Comparison.NONE
            showResult=true;detail=shot.log
        }
        val availableFilms by remember { derivedStateOf { films.filter { it in filmBatch } } }
        val availableLooks by remember { derivedStateOf { arriLooks.keys.filter { it in lookBatch } } }
        fun stepVariant(id:String,step:Int){
            val isFilm=id=="fuji"
            val available=if(isFilm) availableFilms else availableLooks
            val index=available.indexOf(results[id]?.params?.get(if(isFilm) "film" else "look"))
            if((busy && !fillingFilms) || index<0) return
            val next=(if(isFilm) filmBatch else lookBatch).getValue(available[Math.floorMod(index+step,available.size)])
            preferred=id;results[id]=next
            if(style==id){detail=next.log;saved=null}
        }
        fun stepStyle(step:Int):Boolean {
            val available=styles.keys.filter { it in results }
            if(!canBrowse || available.size<2 || style !in available) return false
            viewStyle(available[Math.floorMod(available.indexOf(style)+step,available.size)])
            return true
        }
        SideEffect { stepWithKeyboard={step -> comparison==Comparison.PAIR && stepStyle(step)} }
        fun save(){
            val image=result ?: return
            val file=raw ?: return
            val ext=outputExtension(image.params)
            val dialog=FileDialog(win,"保存 ${ext.uppercase()} 成片",FileDialog.SAVE)
            dialog.directory=saved?.parent ?: raw?.parent
            val suffix=if(image.style in setOf("arri","oppo")) "_"+listOfNotNull(image.params["look"]?.takeIf { it.isNotEmpty() },image.params["display"]).joinToString("_") else image.params["film"]?.let { "_$it" }.orEmpty()
            dialog.file="${raw?.nameWithoutExtension}_${image.style}${suffix}.$ext"
            dialog.isVisible=true
            val chosen=dialog.files.firstOrNull();dialog.dispose()
            if(chosen==null) return
            val dest=if(chosen.extension.equals(ext,true)) chosen else File(chosen.path+".$ext")
            val replace=dest.exists()
            val previousStatus=status
            suspend fun writeSelected(worker:BatchRenderer?){
                saving=true
                task="正在保存全尺寸…"
                try {
                    if(replace){
                        val response=CompletableDeferred<Boolean>()
                        replacePrompt=dest to response
                        val confirmed=try { response.await() } finally { replacePrompt=null }
                        if(!confirmed){status=previousStatus;return}
                    }
                    withContext(Dispatchers.IO){
                        if(!image.previewOnly) saveImage(image.file,dest,replace)
                        else{
                            val tmp=File.createTempFile("render-", "." + ext,session.dir)
                            try{
                                if(worker!=null) worker.write(tmp,image.style,image.params,false)
                                else session.batch(file,image.dcp).use { it.write(tmp,image.style,image.params,false) }
                                saveImage(tmp,dest,replace)
                            }finally{tmp.delete()}
                        }
                    }
                    saved=dest;status="已保存 · ${dest.name}"
                }finally {saving=false}
            }
            if(fillingFilms){
                pendingSave={worker -> try {writeSelected(worker)}catch(e:Exception){detail=e.stackTraceToString();status="保存失败 · 查看详情"}}
            }else job("正在保存…"){writeSelected(null)}
        }
        fun exportSet(){
            val file=raw ?: return
            val profile=selected ?: return
            val id=style
            val options=params.toMap()
            val isFilm=id=="fuji"
            val codes=if(isFilm) films else arriLooks.keys.filter(String::isNotEmpty)
            val picker=javax.swing.JFileChooser().apply {
                fileSelectionMode=javax.swing.JFileChooser.DIRECTORIES_ONLY
                dialogTitle="选择保存位置 · 将新建文件夹导出 ${codes.size} 张全尺寸 PNG"
            }
            if(picker.showSaveDialog(win)!=javax.swing.JFileChooser.APPROVE_OPTION) return
            job("准备导出…"){
                val folder=java.nio.file.Files.createTempDirectory(picker.selectedFile.toPath(),"${file.nameWithoutExtension}_${id}_").toFile()
                session.batch(file,profile).use { worker ->
                    for ((i,code) in codes.withIndex()){
                        task="导出 ${i+1}/${codes.size}";status=task
                        val dest=File(folder,"${file.nameWithoutExtension}_${id}_${code}.png")
                        try { withContext(Dispatchers.IO){worker.write(dest,id,options+((if(isFilm) "film" else "look") to code),false)} }
                        catch(e:Exception){dest.delete();throw IllegalStateException("已导出 $i 张到 $folder\n${e.message}",e)}
                    }
                }
                status="已导出 ${codes.size} 张全尺寸 PNG";detail=folder.absolutePath
            }
        }
        val current=result
        val expected=if(style=="fuji" && params["film"]=="all" && availableFilms.isNotEmpty() && current!=null)
            params.toMap()+("film" to current.params.getValue("film")) else if(style=="arri" && params["look"]=="all" && availableLooks.isNotEmpty() && current!=null) params.toMap()+("look" to current.params.getValue("look")) else params
        val stale=current!=null && (current.style!=style || current.dcp!=selected || current.params!=expected)
        MiuixTheme(colors=lightColorScheme()) {
            detailPhoto?.let { PhotoDetail(it,session){ detailPhoto=null } }
            if(picker) DcpPicker(catalog.orEmpty(),metadata,selected,{picker=false}) {
                selected=it;manual=true;picker=false;status="已手动选择 · ${it.sourceName}"
            }
            cachePrompt?.let { (plan,response) -> CacheDialog(plan){response.complete(it)} }
            replacePrompt?.let { (dest,response) -> OverwriteDialog(dest){response.complete(it)} }
            if(detailOpen) DetailsDialog(detail){detailOpen=false}
            Column(Modifier.fillMaxSize().background(Color(0xfff2f5f3)).padding(horizontal=20.dp, vertical=14.dp)) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.size(41.dp).clip(shape).background(ink),contentAlignment=Alignment.Center){
                        Canvas(Modifier.size(24.dp)) {
                            drawCircle(Color.White, radius=size.width*.42f,style=androidx.compose.ui.graphics.drawscope.Stroke(width=size.width*.07f))
                            drawCircle(Color(0xff9bdebd),radius=size.width*.19f)
                        }
                    }
                    Spacer(Modifier.width(12.dp));Label("AnyCam",25,ink,true)
                    Spacer(Modifier.width(12.dp));Label("RAW 显影室",15,subtle)
                    Spacer(Modifier.weight(1f));PhoneImport(session,!busy){load(it)};Spacer(Modifier.width(8.dp));Action("打开 DNG",!busy){choose()}
                }
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth().weight(1f),horizontalArrangement=Arrangement.spacedBy(14.dp)){
                    Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(20.dp)).background(dark).padding(16.dp)){
                        Row(verticalAlignment=Alignment.CenterVertically){
                            Label("照片预览",17,paper,true,Modifier.weight(1f))
                            if(camera!=null && results.isNotEmpty()) Box(Modifier.clip(shape).background(if(comparison==Comparison.PAIR) Color(0xff354644) else dark).clickable(enabled=canBrowse){
                                viewStyle(if(style in results) style else styles.keys.first { it in results })
                                comparison=Comparison.PAIR
                            }.padding(7.dp)){Label("原图对比",12,paper)}
                            if(results.size>=2) Box(Modifier.clip(shape).background(if(comparison==Comparison.GRID) Color(0xff354644) else dark).clickable(enabled=canBrowse){comparison=Comparison.GRID;showResult=true}.padding(7.dp)){Label(if(results.size==6) "七图对比" else "多图对比",12,paper)}
                            listOf(false to "相机原片",true to "渲染成片").forEach { (isResult,title)->
                                val active=comparison==Comparison.NONE && showResult==isResult
                                Box(Modifier.clip(shape).background(if(active) Color(0xff354644) else dark)
                                    .clickable(enabled=if(isResult) result!=null else raw!=null){comparison=Comparison.NONE;showResult=isResult}
                                    .padding(horizontal=10.dp,vertical=7.dp)){Label(title,12,if(active) paper else Color.LightGray)}
                            }
                        }
                        Box(Modifier.fillMaxWidth().weight(1f).padding(vertical=12.dp),contentAlignment=Alignment.Center){
                            val bitmap=if(showResult) result?.bitmap else camera
                            if(comparison==Comparison.GRID) Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(8.dp)){
                                val columns=if(results.size==6) 4 else 3
                                (listOf("original" to "原图") + styles.filterKeys { it in results }.toList()).chunked(columns).forEach { row ->
                                    Row(Modifier.fillMaxWidth().weight(1f),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                        row.forEach { (id,title) ->
                                            val original=id=="original"
                                            val shot=results[id]
                                            val tile=if(original) camera else shot?.bitmap
                                            Column(Modifier.weight(1f).fillMaxHeight().clip(shape).background(Color(0xff243033))
                                                .clickable(enabled=canBrowse && tile!=null){
                                                    if(!original) viewStyle(id)
                                                    raw?.let { detailPhoto=DetailRequest(it,original,shot) }
                                                }.padding(6.dp)){
                                                Box(Modifier.fillMaxWidth().weight(1f),contentAlignment=Alignment.Center){
                                                    if(tile!=null) Image(tile,title,Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
                                                    else Label("原片预览不可用",12,paper)
                                                }
                                                val caption=when(id){
                                                    "fuji" -> title+" · "+filmName(shot!!.params.getValue("film"))
                                                    "oppo" -> title+" · "+shot!!.params.getValue("look").uppercase()
                                                    "arri" -> title+" · "+shot!!.params.getValue("look").ifEmpty { shot.params.getValue("display").uppercase() }
                                                    else -> title
                                                }
                                                Label(caption,13,paper,true)
                                            }
                                        }
                                        repeat(columns-row.size){Spacer(Modifier.weight(1f))}
                                    }
                                }
                            } else if(comparison==Comparison.PAIR || bitmap!=null) {
                                Row(Modifier.fillMaxSize(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                    if(comparison==Comparison.PAIR) Column(Modifier.weight(1f).fillMaxHeight()){
                                        Label("原图 · DNG 原片预览",13,paper,true)
                                        camera?.let { Image(it,"点击查看原图细节",Modifier.weight(1f).fillMaxWidth().clickable { raw?.let { f->detailPhoto=DetailRequest(f,true,result) } },contentScale=ContentScale.Fit) }
                                    }
                                    Column(Modifier.weight(1f).fillMaxHeight()){
                                        if(comparison==Comparison.PAIR) Label("成片 · ${styles[style]}",13,paper,true)
                                        Box(Modifier.fillMaxWidth().weight(1f),contentAlignment=Alignment.Center){
                                if(bitmap!=null && (comparison!=Comparison.PAIR || result!=null)) Image(bitmap,if(showResult) "渲染成片" else "点击查看原图细节",Modifier.fillMaxSize().clickable { raw?.let { f->detailPhoto=DetailRequest(f,!showResult || comparison==Comparison.PAIR,if(showResult) result else null) } },contentScale=ContentScale.Fit)
                                else Label("请先渲染此风格",14,paper)
                                if(showResult && result!=null && results.size>1){
                                    for(step in listOf(-1,1)){
                                        val previous=step<0
                                        Box(Modifier.align(if(previous) Alignment.CenterStart else Alignment.CenterEnd)
                                            .size(44.dp).clip(androidx.compose.foundation.shape.CircleShape)
                                            .background(Color.Black.copy(alpha=.62f))
                                            .clickable(enabled=canBrowse,onClickLabel=if(previous) "上一个风格" else "下一个风格"){stepStyle(step)},
                                            contentAlignment=Alignment.Center){
                                            Canvas(Modifier.size(21.dp)){
                                                val a=if(previous) .64f else .36f
                                                val b=1f-a
                                                val tip=androidx.compose.ui.geometry.Offset(size.width*b,size.height*.5f)
                                                for(y in listOf(.18f,.82f)) drawLine(Color.White,androidx.compose.ui.geometry.Offset(size.width*a,size.height*y),tip,2.4.dp.toPx(),cap=StrokeCap.Round)
                                            }
                                        }
                                    }
                                }
                                        }
                                    }
                                }
                            }
                            else Column(horizontalAlignment=Alignment.CenterHorizontally){
                                Label(if(raw==null) "将 DNG 拖到这里" else if(busy) task else "原片预览不可用",21,paper,true)
                                Spacer(Modifier.height(8.dp))
                                if(raw==null) Action("选择原片",!busy){choose()} else if(!busy) Label("选择 DCP 后即可渲染",14,Color.LightGray)
                            }
                        }
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
                            Column(Modifier.weight(1f)){
                                Label(raw?.name ?: "尚未导入照片",14,paper,true)
                                Label(if(comparison==Comparison.GRID) "点选照片放大查看" else if(showResult && current!=null) "${styles[current.style]}   /   ${current.dcp.displayName}   /   "+if(stale) "上次渲染 · 参数已改" else if(current.params["display"] in setOf("hdr","uhdr")) "SDR 参考预览 · HDR 成片" else if(current.previewOnly && style=="arri") arriLooks[current.params["look"]].orEmpty()+" · 快速预览" else if(current.previewOnly) "快速预览 · 保存全尺寸" else "全尺寸 PNG"
                                    else if(raw!=null) "点击原片查看细节" else "小米 14 Ultra   /   DNG",12,Color(0xffa6bbb5))
                            }
                            val grid=comparison==Comparison.GRID
                            for(id in listOf("fuji","arri")){
                                val shot=results[id]
                                val available=if(id=="fuji") availableFilms else availableLooks
                                if(grid || (showResult && style==id && shot!=null)){
                                    Box(if(grid) Modifier.weight(1f) else Modifier,contentAlignment=Alignment.Center){
                                        if(shot!=null && (if(grid) available.size>1 else id=="fuji" || available.isNotEmpty())){
                                            FilmStrip(shot,available,canBrowse,compact=grid){stepVariant(id,it)}
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Column(Modifier.width(302.dp).fillMaxHeight().clip(RoundedCornerShape(20.dp)).background(paper).padding(16.dp)){
                        val scroll=rememberScrollState()
                        Box(Modifier.weight(1f)){
                            Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(end=6.dp)){
                                Label("相机与镜头配置",18,ink,true)
                                Label(metadata?.title?.ifBlank { "未知相机" } ?: "打开 DNG 后自动匹配",13,subtle)
                                Label(selected?.let { (if(manual) "手选 · " else "自动 · ")+it.displayName } ?: if(raw!=null) "请选择或导入 DCP" else "DCP 配置",13,jade,true)
                                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                    Action("选择 DCP",!busy,modifier=Modifier.weight(1f)){
                                        job("读取配置库…"){profilesNow();picker=true;status="请选择相机配置"}
                                    }
                                    Action("导入配置",!busy,modifier=Modifier.weight(1f)){importDcp()}
                                }
                                Spacer(Modifier.height(14.dp));Label("相机风格",18,ink,true)
                                Spacer(Modifier.height(8.dp))
                                styles.entries.chunked(2).forEach { pair ->
                                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                        pair.forEach { (id,title)->
                                            val selected=id==style
                                            Box(Modifier.weight(1f).clip(shape).background(if(selected) jade else mist)
                                                .clickable(enabled=canBrowse){preferred=id;style=id;if(comparison!=Comparison.PAIR) comparison=Comparison.NONE;showResult=comparison==Comparison.PAIR || results[id]!=null;detail=results[id]?.log.orEmpty();saved=null}.padding(vertical=9.dp),contentAlignment=Alignment.Center){
                                                Label(title,14,if(selected) paper else ink,true)
                                            }
                                        }
                                    };Spacer(Modifier.height(6.dp))
                                }
                                Spacer(Modifier.height(6.dp))
                                Parameters(style,params,!busy)
                            }
                            VerticalScrollbar(rememberScrollbarAdapter(scroll),Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                        }
                        Spacer(Modifier.height(10.dp))
                        if(busy) Action(task,false,modifier=Modifier.fillMaxWidth()){}
                        else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                            Action(if(params["film"]=="all" || params["look"]=="all") "预览全套" else "单张渲染",raw!=null && selected!=null,modifier=Modifier.weight(1f)){render()}
                            Action("全部渲染",raw!=null && selected!=null,true,Modifier.weight(1f)){render(true)}
                        }
                        Spacer(Modifier.height(6.dp))
                        if(!busy && (params["look"]=="all" || params["film"]=="all")){
                            Action("导出全套全尺寸…",raw!=null && selected!=null,modifier=Modifier.fillMaxWidth()){exportSet()}
                        }
                        Action(if(current?.previewOnly==true) "保存全尺寸…" else "保存成片…",showResult && current!=null && comparison!=Comparison.GRID && !stale && canBrowse && pendingSave==null && !saving,modifier=Modifier.fillMaxWidth()){save()}
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth().heightIn(min=26.dp),verticalAlignment=Alignment.CenterVertically){
                    Box(Modifier.clickable(enabled=!busy){clearCache()}.padding(end=10.dp)){Label("清理缓存",12,jade,true)}
                    Label(if(stale && !busy) "参数已修改 · 请重新渲染" else status,12,subtle,modifier=Modifier.weight(1f))
                    if(saved!=null) Box(Modifier.clickable{Desktop.getDesktop().open(saved!!.parentFile)}.padding(horizontal=8.dp)){Label("打开保存位置",12,jade,true)}
                    if(detail.isNotEmpty()) Box(Modifier.clickable{detailOpen=true}.padding(horizontal=8.dp)){Label("运行详情",12,jade,true)}
                }
            }
        }
    }
}










