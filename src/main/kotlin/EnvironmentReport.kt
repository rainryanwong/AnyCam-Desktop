import java.io.File

private fun jsonString(value:String):String = buildString {
    append('"')
    for(ch in value) when(ch){
        '"' -> append("\\\"")
        '\\' -> append("\\\\")
        '\n' -> append("\\n")
        '\r' -> append("\\r")
        '\t' -> append("\\t")
        else -> if(ch.code<32) append("\\u%04x".format(ch.code)) else append(ch)
    }
    append('"')
}

fun writeEnvironmentReport(dest:File):Int{
    val fields=linkedMapOf<String,String>()
    fun path(name:String,file:File){fields[name]=file.absolutePath}
    path("config",configFile);path("python",python);path("entry",entry)
    path("profiles",profiles);path("arriDir",arriDir)
    fields["deviceRequested"]=renderDevice
    val probe="""
        import sys
        from pathlib import Path
        entry, device = sys.argv[1:]
        if not Path(entry).is_file(): raise FileNotFoundError(entry)
        sys.path.insert(0, str(Path(entry).parent))
        import numpy, rawpy, tifffile, PIL.Image, torch, threadpoolctl
        from anycam import cli
        from anycam.engines import arri, fuji, m9, m10r, m240p, oppo
        if device not in ('cpu','cuda','auto'): raise ValueError('device must be cpu, cuda or auto')
        if not {'arri','fuji','m9','m10r','m240p','oppo'} <= cli.RUNNERS.keys(): raise ValueError('Need AnyCam v1.3.0 engines')
        dev=cli.resolve_device(device)
        if (torch.ones(4,device=dev)*2).sum().item()!=8: raise RuntimeError('Device calculation failed')
        print('Python '+sys.version.split()[0]+' | torch '+torch.__version__+' | device='+cli.device_name(dev))
    """.trimIndent()
    val result=runCatching {runPython(listOf("-c",probe,entry.path,renderDevice)).trim()}
    val depth=runCatching {runPython(listOf("-c","import cv2; from depth_pro_2.model import DepthPro2; import os; from pathlib import Path; root=os.environ.get('ANYCAM_DEPTH_DIR'); print(' '.join(s for s in 'SBLH' if root and all((Path(root)/('DepthPro2-'+s)/f).is_file() for f in ('model.safetensors','config.json'))) or 'no weights')")).trim()}
    fields["depthModels"]=depth.getOrElse { it.toString() }
    fields["runtime"]=if(result.isSuccess) "ok" else "error"
    fields["runtimeDetail"]=result.getOrElse { it.message ?: it.toString() }
    val targets=mapOf("m9" to "M9 Digital Camera","m10r" to "LEICA M10-R","m240p" to "LEICA M (Typ 240)","fuji" to "Fujifilm X100VI","oppo" to "OPPO Find X9 Ultra wide camera 23mm f1.5")
    for((id,name) in targets) fields["targetDcp.$id"]=if(File(profiles,"$name Adobe Standard.dcp").isFile) "present" else "missing"
    for(mm in lenses.keys) fields["xiaomi14Ultra.${mm}mm"]=if(profile(mm).isFile) "present" else "missing"
    val lutDir=File(arriDir,"LUTs")
    fields["arriSDR"]=if(File(lutDir,"ARRI_LogC3-to-Gamma24_Rec709_D65-Classic_33.cube").isFile) "present" else "missing"
    fields["arriHDR"]=if(File(lutDir,"ARRI_LogC3-to-St2084_2K_P3-D65_DW203_v2_65.cube").isFile) "present" else "missing"
    fields["arriLookCount"]=(arriLooks.size-1).toString()
    dest.writeText(fields.entries.joinToString(",\n","{\n","\n}\n") { "  ${jsonString(it.key)}: ${jsonString(it.value)}" },Charsets.UTF_8)
    return if(result.isSuccess) 0 else 1
}
