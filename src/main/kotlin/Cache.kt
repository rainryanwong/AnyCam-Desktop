import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.DirectoryNotEmptyException
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes

val phoneImports: Path get() = Path.of(System.getProperty("java.home")).toRealPath().parent.resolve("手机导入")
private val sessionName = Regex("AnyCam-[0-9]+")
private val importedDir = Regex("DNG-[0-9]+")
private val thumbnail = Regex("thumb-[0-9a-f]{64}\\.jpg")
private val renderName = Regex("render-[0-9]+\\.(png|jpg)")
private fun plainDir(path:Path) = Files.isDirectory(path,NOFOLLOW_LINKS) && path.toRealPath()==path.toAbsolutePath().normalize()
private fun entries(path:Path):List<Path> = Files.newDirectoryStream(path).use { it.toList() }
fun mib(bytes:Long) = "%.1f MiB".format(bytes / 1048576.0)

private fun anotherWindow():Boolean {
    val self=ProcessHandle.current()
    val own=mutableSetOf(self.pid())
    var parent=self.parent().orElse(null)
    while(parent!=null){own.add(parent.pid());parent=parent.parent().orElse(null)}
    return ProcessHandle.allProcesses().use { processes -> processes.anyMatch {
        it.pid() !in own && File(it.info().command().orElse("")).name.equals("AnyCam.exe",true)
    }}
}

data class CacheFile(val path:Path,val size:Long,val modified:Long,val imported:Boolean)
data class CachePlan(val files:List<CacheFile>,val emptyCandidates:Set<Path>,val sharedBusy:Boolean)
fun inspectCache(session:File, imports:Path, sharedBusy:Boolean=anotherWindow()):CachePlan {
    val current=session.toPath().toRealPath()

    val found=mutableListOf<CacheFile>()
    val dirs=mutableSetOf<Path>()
    fun add(path:Path,imported:Boolean=false){
        val attr=Files.readAttributes(path,BasicFileAttributes::class.java,NOFOLLOW_LINKS)
        if(attr.isRegularFile && path.toRealPath()==path) found+=CacheFile(path,attr.size(),attr.lastModifiedTime().toMillis(),imported)
    }
    val sessions=mutableListOf(current)
    if(!sharedBusy) {
        val start=Files.readAttributes(current,BasicFileAttributes::class.java).creationTime()
        sessions+=entries(current.parent).filter { sessionName.matches(it.fileName.toString()) && plainDir(it) &&
            Files.readAttributes(it,BasicFileAttributes::class.java).creationTime()<start &&
            Files.isRegularFile(it.resolve("preview.py"),NOFOLLOW_LINKS) && Files.isRegularFile(it.resolve("phone.ps1"),NOFOLLOW_LINKS) }
    }
    for(dir in sessions){
        for(path in entries(dir)){
            val name=path.fileName.toString()
            if(name=="camera.jpg" || thumbnail.matches(name) || renderName.matches(name)) add(path)
            if(dir!=current && name.matches(Regex("preview-[0-9]+")) && plainDir(path)){
                for(child in entries(path)) if(child.fileName.toString().endsWith(".dng",true) || child.fileName.toString()=="scaled.jpg") add(child)
                dirs.add(path)
            }
        }
    }
    if(!sharedBusy && Files.exists(imports,NOFOLLOW_LINKS) && plainDir(imports)){
        for(dir in entries(imports)){
            if(!importedDir.matches(dir.fileName.toString()) || !plainDir(dir)) continue
            for(path in entries(dir)) if(path.fileName.toString().endsWith(".dng",true)) add(path,true)
            dirs.add(dir)
        }
    }
    return CachePlan(found,dirs,sharedBusy)
}

fun removeCache(plan:CachePlan,includeImports:Boolean,current:File,sharedBusy:Boolean=anotherWindow()):Pair<Int,Long>{
    var total=0L
    var count=0
    val own=current.toPath().toRealPath()

    for(item in plan.files){
        if(item.imported && !includeImports || sharedBusy && item.path.parent!=own) continue
        if(!Files.exists(item.path,NOFOLLOW_LINKS) || !plainDir(item.path.parent)) continue
        val attr=Files.readAttributes(item.path,BasicFileAttributes::class.java,NOFOLLOW_LINKS)
        if(!attr.isRegularFile || attr.size()!=item.size || attr.lastModifiedTime().toMillis()!=item.modified) continue
        Files.delete(item.path)
        total+=item.size;count++
    }
    if(!sharedBusy) for(dir in plan.emptyCandidates){
        if(importedDir.matches(dir.fileName.toString()) && !includeImports) continue
        if(plainDir(dir)) try { Files.delete(dir) } catch(_:DirectoryNotEmptyException){}
    }
    return count to total
}


