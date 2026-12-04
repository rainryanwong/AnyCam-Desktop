import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.DropdownMenu
import androidx.compose.material.DropdownMenuItem
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import top.yukonga.miuix.kmp.basic.*

val ink = Color(0xff192a31)
val subtle = Color(0xff576970)
val jade = Color(0xff207564)
val mist = Color(0xffeef3f2)
val paper = Color.White
val dark = Color(0xff162123)
val shape = RoundedCornerShape(12.dp)

@Composable fun Label(s: String, size: Int = 14, color: Color = ink, bold: Boolean = false, modifier: Modifier = Modifier) {
    Text(text=s, modifier=modifier, color=color, fontSize=size.sp, lineHeight=(size+6).sp,
        fontWeight=if (bold) FontWeight.Bold else FontWeight.Normal, maxLines=2, overflow=TextOverflow.Ellipsis)
}
@Composable fun Action(s: String, enabled: Boolean=true, primary: Boolean=false, modifier: Modifier=Modifier, click: ()->Unit) {
    Button(onClick=click, enabled=enabled, modifier=modifier, insideMargin=PaddingValues(horizontal=14.dp, vertical=8.dp),
        colors=ButtonDefaults.buttonColors(color=if(primary) jade else mist), cornerRadius=12.dp) {
        Label(s, 14, if (!enabled) subtle else if(primary) paper else ink, true)
    }
}
@Composable fun Choice(title: String, current: String, options: Map<String,String>, enabled: Boolean=true, select:(String)->Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min=42.dp),verticalAlignment=Alignment.CenterVertically) {
        Label(title,14,subtle,modifier=Modifier.weight(1f))
        Box {
            Row(Modifier.clip(shape).background(mist).clickable(enabled=enabled){open=true}.padding(horizontal=12.dp,vertical=7.dp)) {
                Label(options[current] ?: current,14)
                Label("  ▾",13,jade)
            }
            DropdownMenu(expanded=open,onDismissRequest={open=false},modifier=Modifier.heightIn(max=320.dp).background(paper)) {
                options.forEach { (v, name) -> DropdownMenuItem(onClick={select(v);open=false}) {Label(name,14,if(v==current) jade else ink,v==current)} }
            }
        }
    }
}
fun optionMap(vararg pairs:Pair<String,String>) = linkedMapOf(*pairs)
fun numbers(range:IntRange) = range.associate { it.toString() to if(it>0) "+$it" else "$it" }
fun defaults(style:String) = mutableMapOf("ev" to "0","denoise" to "off").apply {
    putAll(mapOf("bokeh" to "off","bokeh-lens" to "50","bokeh-fnum" to "","bokeh-focus" to "","bokeh-depth" to "s"))
    if(style=="oppo") putAll(mapOf("look" to "x9u","display" to "sdr","wb" to "camera","lmt" to "auto","tone" to "0","saturation" to "0","warmth" to "0","tint" to "0","lux" to "200"))
    else if(style=="arri") putAll(mapOf("display" to "sdr","look" to ""))
    else if(style=="fuji") putAll(mapOf("film" to "provia","grain" to "off","grain-size" to "small","dr" to "100","color" to "0","highlight" to "0","shadow" to "0"))
    else {
        putAll(mapOf("mono" to "off","contrast" to "0","saturation" to "0","wb" to if(style=="m9") "auto" else "camera"))
        if(style=="m240p") put("mode","standard")
    }
}
@Composable fun Parameters(style:String, p:MutableMap<String,String>, enabled:Boolean) {
    @Composable fun field(key:String,title:String,options:Map<String,String>) {
        Choice(title, p.getValue(key), options, enabled){p[key]=it}
    }
    if(style=="oppo"){
        field("look","大师风格",optionMap("x9u" to "Find X9 Ultra","x8u" to "Find X8 Ultra","x7u" to "Find X7 Ultra"))
        field("display","输出",optionMap("sdr" to "标准 PNG","uhdr" to "Ultra HDR JPEG","hdr" to "HLG · 16 位 PNG"))
        field("wb","白平衡",optionMap("camera" to "沿用原片","3200K" to "3200 K","5200K" to "5200 K","6500K" to "6500 K"))
        field("lmt","场景色彩",mapOf("auto" to "自动")+(0..5).associate { "$it" to "方案 $it" })
        field("lux","场景亮度指数",listOf(50,100,200,280,320,400).associate { "$it" to "$it" })
        if(p["look"]=="x9u"){
            val levels=(-100..100 step 10).associate { "$it" to "$it" }
            field("tone","影调",levels);field("saturation","饱和度",levels)
            field("warmth","冷暖",levels);field("tint","青品偏移",levels)
        }
    } else if(style=="arri"){
        field("look","电影风格",mapOf("all" to "全部预览")+arriLooks)
        field("display","输出",optionMap("sdr" to "标准 SDR","hdr" to "HDR · 16 位 PNG"))
        if(p["display"]=="hdr") Label("窗口显示 SDR 参考图，保存为 HDR 成片。",12,subtle)
    } else if(style=="fuji") {
        field("film","胶片模拟",mapOf("all" to "全部预览") + films.associateWith(::filmName))
        field("grain","颗粒",optionMap("off" to "关闭","weak" to "弱","strong" to "强"))
        if(p["grain"]!="off") field("grain-size","颗粒大小",optionMap("small" to "小","large" to "大"))
        field("dr","动态范围",optionMap("100" to "DR100","200" to "DR200"))
        field("highlight","高光",numbers(-2..4))
        field("shadow","阴影",numbers(-2..4))
        field("color","色彩浓度",numbers(-4..4))
    } else {
        Row(Modifier.fillMaxWidth().height(44.dp),verticalAlignment=Alignment.CenterVertically) {
            Label(if(style=="m9") "M9 黑白" else "黑白模式",15,ink,true,Modifier.weight(1f))
            Switch(checked=p["mono"]=="on",onCheckedChange={p["mono"]=if(it) "on" else "off"}, enabled=enabled)
        }
        val wb = optionMap("camera" to "沿用原片")
        if(style!="m10r") wb["auto"]="机身自动"
        listOf(3200,4500,5200,6500).forEach { wb["${it}K"]="$it K" }
        field("wb","白平衡",wb)
        if(style=="m240p") field("mode","胶片模式",optionMap("standard" to "标准","vivid" to "鲜艳","natural" to "自然"))
        if(style!="m240p" || p["mode"]=="standard"){
            val levels=numbers(if(style=="m10r") -1..1 else -2..2)
            field("contrast","对比度",levels)
            if(p["mono"]!="on") field("saturation","饱和度",levels)
        }
    }
    Spacer(Modifier.height(10.dp))
    Box(Modifier.fillMaxWidth().height(1.dp).background(mist))
    Spacer(Modifier.height(8.dp))
    field("ev","曝光补偿",(-6..6).associate { val n=it/2.0; (if(it==0) "0" else n.toString()) to ((if(n>0) "+" else "")+n+" EV") })
    val characters=optionMap("off" to "关闭","clean" to "圆润","creamy" to "奶油","soap" to "肥皂泡","nisen" to "二线性","cateye" to "猫眼","onion" to "洋葱圈","blades" to "七叶光圈","summilux" to "Summilux 50 mm","swirl" to "旋焦 50 mm","soft" to "柔焦 85 mm","stf" to "STF 135 mm")
    Choice("景深虚化",p.getValue("bokeh"),characters,enabled){p["bokeh"]=it;p["bokeh-fnum"]=""}
    if(p["bokeh"]!="off"){
        val fixed=p["bokeh"] in listOf("summilux","swirl","soft","stf")
        if(!fixed) field("bokeh-lens","虚拟焦距",listOf(35,50,85,135).associate { "$it" to "$it mm" })
        val minAperture=when(p["bokeh"]){"summilux","swirl"->1.4;"soft","stf"->2.8;else->0.7}
        field("bokeh-fnum","光圈",mapOf("" to "镜头默认")+listOf(0.7,1.0,1.4,1.8,2.0,2.8,4.0,5.6,8.0,11.0,16.0,22.0).filter { it>=minAperture }.associate { "$it" to "f/$it" })
        field("bokeh-focus","对焦距离",mapOf("" to "自动")+listOf(0.5,1.0,1.5,2.0,3.0,5.0,10.0).associate { "$it" to "$it 米" })
        val depth=p.getValue("bokeh-depth")
        val models=optionMap("s" to "自动估深 · S","b" to "自动估深 · B","l" to "自动估深 · L","h" to "自动估深 · H+")
        if(depth !in models) models[depth]=java.io.File(depth).name
        models["file"]="选择深度图 .npy…"
        Choice("深度来源",depth,models,enabled){value ->
            if(value!="file") p["bokeh-depth"]=value
            else {
                val picker=javax.swing.JFileChooser().apply { fileFilter=javax.swing.filechooser.FileNameExtensionFilter("米制深度图 (*.npy)","npy") }
                if(picker.showOpenDialog(null)==javax.swing.JFileChooser.APPROVE_OPTION) p["bokeh-depth"]=picker.selectedFile.absolutePath
            }
        }
    }
    field("denoise","降噪",optionMap("off" to "关闭","low" to "低","medium" to "中","high" to "高"))
}


fun filmName(id:String)=id.replace('_',' ').uppercase()

@Composable fun FilmStrip(shot:ResultImage, available:List<String>, enabled:Boolean, compact:Boolean, step:(Int)->Unit){
    val fuji=shot.style=="fuji"
    val film=shot.params.getValue(if(fuji) "film" else "look")
    val multiple=available.size>1
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center){
        @Composable fun arrow(direction:Int){
            val back=direction<0
            Box(Modifier.size(32.dp).clip(shape).background(Color(0xff354644))
                .clickable(enabled=enabled,onClickLabel=if(back) "上一款风格" else "下一款风格"){step(direction)},
                contentAlignment=Alignment.Center){
                Canvas(Modifier.size(16.dp)){
                    val dx=if(back) -3.dp.toPx() else 3.dp.toPx()
                    val dy=5.dp.toPx()
                    val tip=Offset(center.x+dx,center.y)
                    for(y in listOf(-dy,dy)) drawLine(paper,Offset(center.x-dx,center.y+y),tip,2.dp.toPx(),cap=StrokeCap.Round)
                }
            }
        }
        if(multiple) arrow(-1)
        val name=if(fuji) "富士 · "+filmName(film) else "ARRI · "+film.ifEmpty { "标准" }
        val position="${available.indexOf(film)+1} / ${available.size}"
        Label(if(compact) position else if(multiple) "$name  $position" else name,12,paper,true,Modifier.padding(horizontal=6.dp))
        if(multiple) arrow(1)
    }
}
