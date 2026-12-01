import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.HexFormat
import java.util.Locale
import java.util.zip.ZipFile

private const val MAX_DCP_BYTES = 16 * 1024 * 1024
private val lensSuffix = Regex("^(.+?) (rear|back|front)(?: (.*?))? camera(?: (.*))?$", RegexOption.IGNORE_CASE)
private fun String.modelKey() = lowercase(Locale.ROOT).filter(Char::isLetterOrDigit)

data class RawCamera(
    val make: String, val model: String, val uniqueModel: String, val lens: String,
    val focal: Double, val equivalent: Double, val xiaomiLens: Int
) {
    val title get() = uniqueModel.ifBlank { model.ifBlank { make } }
    private val combinedModel get() = if (model.startsWith(make, ignoreCase = true)) model else "$make $model"
    private val keys = listOf(combinedModel, uniqueModel, model).flatMap { value ->
        listOf(value.modelKey(), cameraBody(value).modelKey())
    }.filter(String::isNotEmpty).toSet()
    val bodyKeys = keys + when {
        keys.any { it.contains("24030pn60g") || it.contains("24031pn0dc") } -> setOf("xiaomi14ultra")
        keys.any { it == "vog l29".modelKey() || it == "huaweivogl29" } -> setOf("huaweip30pro")
        else -> emptySet()
    }
}

private fun cameraBody(model: String) = lensSuffix.matchEntire(model)?.groupValues?.get(1) ?: model

data class DcpProfile(val file: File, val model: String, val name: String, val sourceName: String, val builtIn: Boolean, val unsupported: String?) {
    val title get() = model.ifBlank { sourceName.removeSuffix(".dcp") }
    val displayName get() = if(builtIn) lenses.entries.firstOrNull { profile(it.key)==file }?.let { "${it.key} mm · 小米内置" } ?: title else sourceName.dropLast(4)
    val bodyKey get() = cameraBody(model).modelKey()
    val lensKey get() = lensSuffix.matchEntire(model)?.let { match ->
        val (_, side, optical, descriptor) = match.destructured
        val key = optical.modelKey()
        when {
            side.equals("front", true) -> "front"
            key in setOf("main", "wide", "standard") -> "wide"
            key.isEmpty() && descriptor.isEmpty() -> "rear"
            else -> (optical + descriptor).modelKey()
        }
    }
}

fun nearbyProfiles(camera: RawCamera, catalog: List<DcpProfile>) = catalog.filter { it.bodyKey in camera.bodyKeys }

fun matchProfile(camera: RawCamera, catalog: List<DcpProfile>): DcpProfile? {
    val candidates = nearbyProfiles(camera, catalog).filter { it.unsupported == null }
    if (candidates.isEmpty()) return null
    val exactLens = candidates.filter {
        val namedLens = camera.lens.modelKey()
        it.lensKey != null && (it.model.equals(camera.uniqueModel, true) || it.model.equals(camera.model, true) ||
            (namedLens.isNotEmpty() && (namedLens == it.lensKey || namedLens == it.model.modelKey() ||
                namedLens == it.model.substringAfter(cameraBody(it.model)).modelKey())))
    }
    val identifiedLens = when {
        "xiaomi14ultra" in camera.bodyKeys -> lenses[camera.xiaomiLens]?.let {
            if (it == "Wide") "wide" else it.modelKey()
        }
        "googlepixel4xl" in camera.bodyKeys && kotlin.math.abs(camera.focal - 5.84) < 0.01 -> "telephoto"
        "samsunggalaxys23ultra" in camera.bodyKeys && kotlin.math.abs(camera.focal - 27.2) < 0.05 -> "supertelephoto"
        else -> null
    }
    val matches = when {
        exactLens.isNotEmpty() -> exactLens
        identifiedLens != null -> candidates.filter { it.lensKey == identifiedLens }
        else -> if(candidates.all { it.lensKey == null }) candidates else emptyList()
    }
    return matches.singleOrNull() ?: matches.filter { it.builtIn }.singleOrNull()
}

private fun readProfile(data: ByteArray, file: File, sourceName: String, builtIn: Boolean = false): DcpProfile {
    require(data.size >= 10) { "DCP 文件不完整" }
    val order = when (data.copyOfRange(0, 2).toString(Charsets.US_ASCII)) {
        "II" -> ByteOrder.LITTLE_ENDIAN
        "MM" -> ByteOrder.BIG_ENDIAN
        else -> throw IllegalArgumentException("无法识别 DCP 文件头")
    }
    val buffer = ByteBuffer.wrap(data).order(order)
    fun short(at: Int) = buffer.getShort(at).toInt() and 0xffff
    fun uint(at: Int) = buffer.getInt(at).toLong() and 0xffffffffL
    require(short(2) == 0x4352) { "这不是 DCP 文件" }
    val offset = uint(4)
    require(offset in 8L..data.size.toLong() - 2L) { "DCP 索引无效" }
    val start = offset.toInt() + 2
    val count = short(offset.toInt())
    require(start + count * 12 <= data.size) { "DCP 索引不完整" }
    var model = ""
    var name = ""
    var matrix = false
    var unsupported: String? = null
    for (i in 0 until count) {
        val entry = start + i * 12
        val tag = short(entry)
        if(tag==50721){
            val components=uint(entry+4)
            require(short(entry+2)==10 && components>0 && uint(entry+8)+8L*components<=data.size) { "DCP 的颜色矩阵不完整" }
            matrix=true
            if(components!=9L) unsupported="当前引擎仅支持三通道相机"
        }
        if(tag==50937 && short(entry+2)==4 && uint(entry+4)==3L){
            val at=uint(entry+8)
            require(at+12<=data.size) { "DCP 的颜色表不完整" }
            if(uint(at.toInt()+8)!=1L) unsupported="当前引擎不支持三维色相表"
        }
        if (tag !in setOf(50708, 50936) || short(entry + 2) != 2) continue
        val length = uint(entry + 4)
        val at = if (length <= 4) (entry + 8).toLong() else uint(entry + 8)
        require(at + length <= data.size) { "DCP 的相机或配置名称不完整" }
        val value = String(data, at.toInt(), length.toInt(), Charsets.UTF_8).substringBefore('\u0000').trim()
        if (tag == 50708) model = value else name = value
    }
    require(matrix) { "缺少 DCP 颜色矩阵" }
    return DcpProfile(file, model, name, sourceName, builtIn, unsupported)
}

data class DcpImport(val added: Int, val duplicates: Int, val failures: List<String>)

class DcpLibrary(private val root: File) {
    constructor() : this(File(System.getenv("LOCALAPPDATA") ?: System.getProperty("user.home"), "AnyCam/DCP"))

    fun catalog(): List<DcpProfile> {
        val stock = lenses.keys.map { profile(it) }.filter(File::isFile).mapNotNull { load(it, true) }
        val imported = root.listFiles().orEmpty().filter(File::isDirectory).flatMap { folder ->
            folder.listFiles().orEmpty().filter { it.isFile && it.extension.equals("dcp", true) }.mapNotNull { load(it, false) }
        }
        return (stock + imported).sortedWith(compareBy({ it.title.lowercase(Locale.ROOT) }, { !it.builtIn }, { it.sourceName }))
    }

    private fun load(file: File, builtIn: Boolean): DcpProfile? = try {
        readProfile(file.inputStream().use { it.readNBytes(MAX_DCP_BYTES + 1) }, file, file.name, builtIn)
    } catch (_: IOException) { null } catch (_: IllegalArgumentException) { null }

    fun importFiles(files: List<File>): DcpImport {
        Files.createDirectories(root.toPath())
        var added = 0
        var duplicates = 0
        val failures = mutableListOf<String>()

        fun importOne(name: String, read: () -> ByteArray) {
            try {
                val bytes = read()
                require(bytes.size <= MAX_DCP_BYTES) { "超过 16 MiB" }
                val baseName = name.substringAfterLast('/').substringAfterLast('\\')
                    .dropLast(4).replace(Regex("[\\p{Cntrl}<>:\"/\\\\|?*]"), "_").take(120).trim(' ', '.')
                val hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
                val folder = File(root, hash)
                val dest = File(folder, "${baseName.ifBlank { "Profile" }}.dcp")
                readProfile(bytes, dest, dest.name)
                if (folder.listFiles()?.any { it.isFile && it.extension.equals("dcp", true) } == true) {
                    duplicates++
                    return
                }
                Files.createDirectories(folder.toPath())
                val temp = Files.createTempFile(folder.toPath(), ".import-", ".tmp")
                try {
                    Files.write(temp, bytes)
                    Files.move(temp, dest.toPath(), StandardCopyOption.ATOMIC_MOVE)
                    added++
                } finally { Files.deleteIfExists(temp) }
            } catch (e: IOException) { failures.add("$name · ${e.message}") }
            catch (e: IllegalArgumentException) { failures.add("$name · ${e.message}") }
        }

        for (file in files) {
            when (file.extension.lowercase(Locale.ROOT)) {
                "dcp" -> importOne(file.name) { file.inputStream().use { it.readNBytes(MAX_DCP_BYTES + 1) } }
                "zip" -> try {
                    ZipFile(file).use { zip ->
                        val entries = zip.entries().asSequence().filter { !it.isDirectory && it.name.endsWith(".dcp", true) }
                        var found = false
                        for (entry in entries) {
                            found = true
                            importOne(entry.name) { zip.getInputStream(entry).use { it.readNBytes(MAX_DCP_BYTES + 1) } }
                        }
                        if (!found) failures.add("${file.name} · 没找到 DCP 文件")
                    }
                } catch (e: IOException) { failures.add("${file.name} · ${e.message}") }
                else -> failures.add("${file.name} · 请选择 DCP 或 ZIP 文件")
            }
        }
        return DcpImport(added, duplicates, failures)
    }
}
