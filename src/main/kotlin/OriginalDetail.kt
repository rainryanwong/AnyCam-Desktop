import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.*
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

data class DetailRequest(val raw:File,val original:Boolean,val result:ResultImage?)

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun PhotoDetail(request:DetailRequest,session:Session,close:()->Unit) {
    var photos by remember(request){mutableStateOf(emptyList<Pair<ImageBitmap,String>>())}
    var error by remember(request){mutableStateOf<String?>(null)}
    LaunchedEffect(request){
        try {
            photos=withContext(Dispatchers.IO){
                buildList {
                    if(request.original) add(session.originalDetail(request.raw))
                    request.result?.let { add(session.resultDetail(request.raw,it)) }
                }
            }
        } catch(e:Exception){error=e.message ?: "读取失败"}
    }
    val paired=request.original && request.result!=null
    val title=if(paired) "原图与成片细节" else if(request.original) "原图细节" else "成片细节"
    val screen=java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
    StudioDialog(title,minOf(if(paired) 1200 else 1020,screen.width).dp,minOf(740,screen.height).dp,close){
        if(photos.isEmpty()){
            Label(error ?: if(request.result?.previewOnly==true) "正在生成全尺寸细节…" else "正在读取照片细节…")
            Action("返回",click=close)
        }else{
            var viewport by remember {mutableStateOf(IntSize.Zero)}
            // Zoom is relative to fitting each photo. The centre is in normalized image coordinates.
            var zoom by remember {mutableFloatStateOf(1f)}
            var focus by remember {mutableStateOf(Offset(.5f,.5f))}
            fun fitScale(image:ImageBitmap)=if(viewport.width==0 || viewport.height==0) 1f else
                minOf(viewport.width.toFloat()/image.width,viewport.height.toFloat()/image.height)
            fun clampFocus(point:Offset,z:Float):Offset{
                val mx=photos.maxOf { (im,_)->minOf(.5f,viewport.width/(2f*im.width*fitScale(im)*z)) }
                val my=photos.maxOf { (im,_)->minOf(.5f,viewport.height/(2f*im.height*fitScale(im)*z)) }
                return Offset(point.x.coerceIn(mx,1f-mx),point.y.coerceIn(my,1f-my))
            }
            val centerPoint=clampFocus(focus,zoom)
            fun zoomAt(value:Float,image:ImageBitmap,anchor:Offset=Offset.Zero){
                val fit=fitScale(image)
                val next=value.coerceIn(minOf(1f,1f/fit),maxOf(8f,8f/fit))
                val change=(1f/zoom-1f/next)/fit
                focus=clampFocus(centerPoint+Offset(anchor.x/image.width,anchor.y/image.height)*change,next)
                zoom=next
            }
            fun reset(){zoom=1f;focus=Offset(.5f,.5f)}
            Row(Modifier.weight(1f).fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                photos.forEachIndexed { index,(image,source)->
                    val scale=fitScale(image)*zoom
                    Column(Modifier.weight(1f).fillMaxHeight()){
                        Label("$source · ${image.width} × ${image.height} · ${(100*scale).roundToInt()}%",14)
                        Spacer(Modifier.height(6.dp))
                        Canvas(Modifier.weight(1f).fillMaxWidth().clipToBounds().background(dark)
                            .onSizeChanged {if(index==0) viewport=it}
                            .onPointerEvent(PointerEventType.Scroll){
                                val c=it.changes.first()
                                if(c.scrollDelta.y!=0f){
                                    zoomAt(zoom*(if(c.scrollDelta.y<0) 1.25f else .8f),image,c.position-Offset(size.width/2f,size.height/2f))
                                    c.consume()
                                }
                            }
                            .pointerInput(image,scale,viewport){detectDragGestures { c,d ->
                                c.consume()
                                focus=clampFocus(clampFocus(focus,zoom)-Offset(d.x/(scale*image.width),d.y/(scale*image.height)),zoom)
                            }}
                            .pointerInput(image,scale,centerPoint,viewport){detectTapGestures(onDoubleTap={p->
                                if(zoom==1f) zoomAt(1f/fitScale(image),image,p-Offset(size.width/2f,size.height/2f)) else reset()
                            })}
                        ){
                            withTransform({
                                translate(center.x-centerPoint.x*image.width*scale,center.y-centerPoint.y*image.height*scale)
                                scale(scale,scale,Offset.Zero)
                            }) {drawImage(image)}
                        }
                    }
                }
            }
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Label(if(paired) "两侧联动 · 滚轮缩放，拖动查看" else "滚轮缩放，拖动查看",14,subtle,modifier=Modifier.weight(1f))
                Action("适应窗口"){reset()}
                Action("100%"){zoomAt(1f/fitScale(photos.first().first),photos.first().first)}
                Action("返回",primary=true,click=close)
            }
        }
    }
}
