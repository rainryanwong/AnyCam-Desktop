import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Base64
import java.util.Properties
import javax.imageio.ImageIO
import kotlin.math.max

val lenses = linkedMapOf(12 to "Ultrawide", 23 to "Wide", 75 to "Telephoto", 120 to "Super Telephoto")
val styles = linkedMapOf("m9" to "Leica M9", "m10r" to "Leica M10-R", "m240p" to "Leica M240P", "fuji" to "Fujifilm X100VI", "arri" to "ARRI LogC3", "oppo" to "OPPO 大师模式")
val films = "provia velvia astia classic_chrome reala_ace pro_neg_hi pro_neg_std classic_neg nostalgic_neg eterna bleach_bypass acros acros_ye acros_r acros_g monochrome monochrome_ye monochrome_r monochrome_g sepia".split(" ")
val appDir = File(System.getProperty("application.dir") ?: File(System.getProperty("java.home")).parent).absoluteFile
val configFile = File(appDir,"AnyCam.properties")
private val config = Properties().apply {
    if(configFile.isFile) configFile.readText(Charsets.UTF_8).removePrefix("\uFEFF").reader().use { load(it) }
}
private fun appPath(path:String)=appDir.resolve(path).normalize()
private val base=appPath(config.getProperty("engineRoot","engine"))
val python=appPath(config.getProperty("python",File(base,".venv/Scripts/python.exe").path))
val entry=appPath(config.getProperty("entry",File(base,"source/run_anycam.py").path))
private val localProfiles=File(base,"inputs/adobe-profiles/commonappdata/Adobe/CameraRaw/CameraProfiles/Adobe Standard")
private val installedProfiles=File(System.getenv("ProgramData") ?: "C:/ProgramData","Adobe/CameraRaw/CameraProfiles/Adobe Standard")
val profiles=appPath(config.getProperty("profiles") ?: System.getenv("ANYCAM_ADOBE_DIR")
    ?: (if(localProfiles.isDirectory) localProfiles else installedProfiles).path)
val arriDir=appPath(config.getProperty("arriDir") ?: System.getenv("ANYCAM_ARRI_DIR") ?: File(base,"inputs/arri-logc3").path)
val renderDevice=config.getProperty("device","auto").trim().lowercase()
private fun checkedDevice():String {
    require(renderDevice in setOf("auto","cpu","cuda")){"AnyCam.properties 的 device 应为 auto、cpu 或 cuda"}
    return renderDevice
}
val arriLooks by lazy {
    mapOf("" to "标准电影色彩") + File(arriDir,"LookLibrary").listFiles().orEmpty()
        .filter { it.extension.equals("cube",true) }.sortedBy { it.name }
        .associate { it.name.substringBefore(' ') to it.nameWithoutExtension }
}
fun profile(mm: Int) = File(profiles, "Xiaomi 14 Ultra Rear ${lenses.getValue(mm)} Camera Adobe Standard.dcp")

private fun pythonBuilder(args:List<String>):ProcessBuilder {
    require(python.isFile) { "找不到 Python：$python。请让本机 AI 按 HANDOFF.md 配置显影环境。" }
    val builder = ProcessBuilder(listOf(python.path) + args).redirectErrorStream(true)
    builder.environment()["PYTHONIOENCODING"] = "utf-8"
    builder.environment()["ANYCAM_ADOBE_DIR"]=profiles.path
    builder.environment()["ANYCAM_ARRI_DIR"]=arriDir.path
    config.getProperty("depthDir")?.takeIf { it.isNotBlank() }?.let { builder.environment()["ANYCAM_DEPTH_DIR"]=appPath(it).path }
    return builder
}
fun runPython(args:List<String>):String {
    val process=pythonBuilder(args).start()
    val log = process.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    check(process.waitFor() == 0) { log.trim().ifEmpty { "Python 返回错误" } }
    return log
}
fun preview(file: File): ImageBitmap = ImageIO.createImageInputStream(file).use { stream ->
    val reader = ImageIO.getImageReaders(stream).next()
    try {
        reader.input = stream
        val sample = max(1, max(reader.getWidth(0), reader.getHeight(0)) / 1500)
        val param = reader.defaultReadParam.apply { setSourceSubsampling(sample, sample, 0, 0) }
        reader.read(0, param).toComposeImageBitmap()
    } finally { reader.dispose() }
}

class Session {
    val dir = Files.createTempDirectory("AnyCam-").toFile()
    private val helper = File(dir, "preview.py").also { target ->
        javaClass.getResourceAsStream("/preview.py")!!.use { source -> target.outputStream().use { source.copyTo(it) } }
    }
    fun batch(raw:File,selected:DcpProfile):BatchRenderer{
        val script=File(dir,"batch.py")
        if(!script.exists()) javaClass.getResourceAsStream("/batch.py")!!.use { input -> script.outputStream().use(input::copyTo) }
        return BatchRenderer(dir,script,raw,selected)
    }
    fun originalDetail(raw:File):Pair<ImageBitmap,String> {
        val file=File.createTempFile("original-detail-", ".png", dir)
        try {
            val kind=runPython(listOf(helper.path,raw.path,file.path,"0")).trim().lineSequence().last()
            val source=if(kind=="RAW") "RAW 解码预览" else "相机内嵌预览"
            return ImageIO.read(file).toComposeImageBitmap() to source
        } finally { file.delete() }
    }
    fun resultDetail(raw:File, shot:ResultImage):Pair<ImageBitmap,String> {
        val hdr=shot.params["display"] in setOf("hdr","uhdr")
        val name=listOfNotNull(styles[shot.style],shot.params["film"]?.let(::filmName),
            shot.params["look"]?.takeIf { it.isNotBlank() }?.uppercase(),
            if(hdr) "SDR 参考" else null).joinToString(" · ")
        if(!shot.previewOnly && !hdr) return ImageIO.read(shot.file).toComposeImageBitmap() to name
        val reference=File.createTempFile("detail-", ".png",dir)
        try {
            val params=if(hdr) shot.params+("display" to "sdr") else shot.params
            runPython(listOf(entry.path,shot.style,"--raw",raw.path,"--dcp",shot.dcp.file.path,
                "--device",checkedDevice(),"--out",reference.path)+renderOptions(params))
            return ImageIO.read(reference).toComposeImageBitmap() to name
        } finally {reference.delete()}
    }
    fun inspect(raw: File): Pair<RawCamera, ImageBitmap?> {
        val thumb = File(dir, "camera.jpg")
        Files.deleteIfExists(thumb.toPath())
        val log = runPython(listOf(helper.path, raw.path, thumb.path))
        val mm = log.lineSequence().firstNotNullOfOrNull { it.trim().toIntOrNull() } ?: 0
        val fields = log.lineSequence().first { it.startsWith("DCPMETA\t") }.split('\t')
        fun decoded(i: Int) = String(Base64.getDecoder().decode(fields[i]), Charsets.UTF_8)
        val camera = RawCamera(decoded(1), decoded(2), decoded(3), decoded(4), fields[5].toDouble(), fields[6].toDouble(), mm)
        return camera to if (thumb.isFile) preview(thumb) else null
    }
    fun render(raw: File, selected: DcpProfile, style: String, params: Map<String,String>): ResultImage {
        val dcp = selected.file
        require(dcp.isFile && entry.isFile) { "找不到显影引擎或 DCP 配置。\n$entry\n$dcp" }
        val file = File.createTempFile("render-", "."+outputExtension(params), dir)
        try {
            val args = mutableListOf(entry.path, style, "--raw", raw.path, "--dcp", dcp.path, "--device", checkedDevice(), "--out", file.path)
            args.addAll(renderOptions(params))
            val log = runPython(args)
            val bitmap=if(params["display"] in setOf("hdr","uhdr")){
                val reference=File.createTempFile("sdr-preview-", ".png", dir)
                try {
                    val sdr=args.toMutableList()
                    sdr[sdr.indexOf("--display")+1]="sdr"
                    sdr[sdr.indexOf("--out")+1]=reference.path
                    runPython(if(params["bokeh"]=="off") sdr+"--half-size" else sdr)
                    preview(reference)
                } finally { reference.delete() }
            } else preview(file)
            return ResultImage(file, bitmap, "DCP: ${selected.sourceName}\n$log", style, selected, params.toMap())
        } catch (e: Exception) { file.delete(); throw e }
    }
}
data class ResultImage(val file: File, val bitmap: ImageBitmap, val log: String, val style: String, val dcp: DcpProfile, val params: Map<String,String>, val previewOnly:Boolean=false)
fun outputExtension(params:Map<String,String>)=if(params["display"]=="uhdr") "jpg" else "png"
private fun renderOptions(params:Map<String,String>)=buildList {
    for((key,value) in params){
        if(value.isEmpty() || (key.startsWith("bokeh-") && params["bokeh"]=="off")) continue
        if(params["look"] in setOf("x7u","x8u") && key in setOf("tone","saturation","warmth","tint")) continue
        when(key){
            "mono" -> if(value=="on") add("--mono")
            "look" -> if(value.isNotEmpty()) {add("--look");add(value)}
            else -> {add("--$key");add(value)}
        }
    }
}

class BatchRenderer(private val dir:File,script:File,raw:File,private val selected:DcpProfile):java.io.Closeable {
    private val errors=File.createTempFile("batch-", ".log", dir)
    private val process=pythonBuilder(listOf("-u",script.path,entry.parent,raw.path,selected.file.path,checkedDevice()))
        .redirectErrorStream(false).redirectError(errors).start()
    private val input=process.outputStream.bufferedWriter()
    private val output=process.inputStream.bufferedReader()
    fun write(dest:File,style:String,params:Map<String,String>,small:Boolean):String {
        val request=listOf(if(small) "preview" else "full",dest.path,style)+renderOptions(params)
        input.write(request.joinToString("\t"){Base64.getEncoder().encodeToString(it.toByteArray(Charsets.UTF_8))})
        input.newLine();input.flush()
        val reply=output.readLine() ?: error(errors.readText().ifBlank { "批量渲染引擎已退出" })
        val parts=reply.split('\t',limit=2)
        check(parts.size==2){reply}
        val log=String(Base64.getDecoder().decode(parts[1]),Charsets.UTF_8)
        check(parts[0]=="OK"){log}
        return log
    }
    fun shot(style:String,params:Map<String,String>,small:Boolean):ResultImage {
        val file=File.createTempFile("render-", if(small) ".png" else "."+outputExtension(params),dir)
        try {
            val log=write(file,style,params,small)
            val bitmap=if(!small && params["display"] in setOf("hdr","uhdr")){
                val reference=File.createTempFile("render-", ".png",dir)
                try {write(reference,style,params,true);preview(reference)} finally {reference.delete()}
            } else preview(file)
            return ResultImage(file,bitmap,"DCP: ${selected.sourceName}\n$log",style,selected,params,small)
        }catch(e:Exception){file.delete();throw e}
    }
    override fun close(){
        try { input.close() } finally {
            process.destroy()
            output.close()
            process.waitFor()
            errors.delete()
        }
    }
}
fun saveImage(source: File, dest: File, replace: Boolean) {
    val tmp = Files.createTempFile(dest.absoluteFile.parentFile.toPath(), ".anycam-", ".png")
    try {
        Files.copy(source.toPath(), tmp, StandardCopyOption.REPLACE_EXISTING)
        if (replace) Files.move(tmp,dest.toPath(),StandardCopyOption.REPLACE_EXISTING)
        else Files.move(tmp,dest.toPath())
    } finally { Files.deleteIfExists(tmp) }
}

