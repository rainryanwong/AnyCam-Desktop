import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.*
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.File

@Composable
fun StudioDialog(title:String,width:Dp,height:Dp,onClose:()->Unit,body:@Composable ColumnScope.()->Unit){
    DialogWindow(onCloseRequest=onClose,title=title,state=rememberDialogState(width=width,height=height),
        onPreviewKeyEvent={if(it.key==Key.Escape && it.type==KeyEventType.KeyDown){onClose();true}else false}){
        MiuixTheme(colors=lightColorScheme()){
            Column(Modifier.fillMaxSize().background(Color(0xfff2f5f3)).padding(20.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                Label(title,22,ink,true)
                body()
            }
        }
    }
}

@Composable private fun DialogCard(body:@Composable ColumnScope.()->Unit){
    Column(Modifier.fillMaxWidth().background(paper,RoundedCornerShape(16.dp)).padding(16.dp),
        verticalArrangement=Arrangement.spacedBy(6.dp),content=body)
}
@Composable private fun Actions(content:@Composable RowScope.()->Unit){
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp,Alignment.End),content=content)
}

@Composable fun CacheDialog(plan:CachePlan,finish:(Boolean?)->Unit){
    var include by remember(plan){mutableStateOf(false)}
    val previews=plan.files.filterNot { it.imported }
    val imports=plan.files.filter { it.imported }
    val bytes=previews.sumOf { it.size } + if(include) imports.sumOf { it.size } else 0L
    StudioDialog("清理缓存",495.dp,402.dp,{finish(null)}){
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){
            DialogCard {
                Row(verticalAlignment=Alignment.CenterVertically){
                    Label("预览与渲染缓存",16,ink,true,Modifier.weight(1f))
                    Label(mib(previews.sumOf { it.size }),18,jade,true)
                }
                Label("${previews.size} 个临时文件 · 未保存的成片可重新渲染",13,subtle)
            }
            DialogCard {
                Row(verticalAlignment=Alignment.CenterVertically){
                    Column(Modifier.weight(1f)){
                        Label("同时清理手机导入副本",16,ink,true)
                        Label(if(plan.sharedBusy)"请先关闭其他 AnyCam 窗口" else "${imports.size} 张 DNG · ${mib(imports.sumOf { it.size })}",13,subtle)
                    }
                    Switch(checked=include,onCheckedChange={include=it},enabled=imports.isNotEmpty())
                }
                if(include) Label("将删除电脑上的导入副本，包括当前打开的副本。请确认原片已有备份。",13,Color(0xff904320))
            }
        }
        Actions {
            Action("取消"){finish(null)}
            Action("清理 · ${mib(bytes)}",enabled=previews.isNotEmpty() || include,primary=true){finish(include)}
        }
    }
}

@Composable fun DetailsDialog(log:String,close:()->Unit){
    var copied by remember(log){mutableStateOf(false)}
    StudioDialog("运行详情",665.dp,425.dp,close){
        val scroll=rememberScrollState()
        Box(Modifier.weight(1f).fillMaxWidth().background(dark,RoundedCornerShape(16.dp)).padding(16.dp)){
            Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(end=10.dp)){
                SelectionContainer {
                    Text(log,color=Color(0xffe0eee8),fontSize=14.sp,lineHeight=22.sp,fontFamily=FontFamily.Monospace)
                }
            }
            VerticalScrollbar(rememberScrollbarAdapter(scroll),Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
        Actions{
            Action(if(copied)"已复制" else "复制详情"){
                try { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(log),null);copied=true }
                catch(_:IllegalStateException){copied=false}
            }
            Action("完成",primary=true,click=close)
        }
    }
}

@Composable fun OverwriteDialog(file:File,finish:(Boolean)->Unit){
    StudioDialog("替换已有成片？",485.dp,300.dp,{finish(false)}){
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())){
            DialogCard{
                Label("已有同名文件",16,ink,true)
                SelectionContainer { Text(file.absolutePath,color=subtle,fontSize=14.sp) }
            }
        }
        Actions{Action("取消"){finish(false)};Action("替换文件",primary=true){finish(true)}}
    }
}
