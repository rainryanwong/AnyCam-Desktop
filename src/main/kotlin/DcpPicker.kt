import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.OutlinedTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp

@Composable fun DcpPicker(catalog:List<DcpProfile>,camera:RawCamera?,selected:DcpProfile?,close:()->Unit,choose:(DcpProfile)->Unit){
    var query by remember { mutableStateOf("") }
    val related=remember(camera,catalog){camera?.let {nearbyProfiles(it,catalog)}.orEmpty()}
    var relatedOnly by remember { mutableStateOf(related.isNotEmpty()) }
    val rows=remember(query,relatedOnly,catalog){
        val terms=query.trim().split(Regex("""\s+"""))
        (if(relatedOnly) related else catalog).filter { p ->
            terms.all { t -> listOf(p.model,p.name,p.sourceName,p.displayName).any { it.contains(t,true) } }
        }
    }
    StudioDialog("选择 DCP",610.dp,540.dp,close){
        OutlinedTextField(query,{query=it},modifier=Modifier.fillMaxWidth(),singleLine=true,label={Label("搜索型号、镜头或配置名")})
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
            Action("当前相机 · ${related.size}",related.isNotEmpty(),relatedOnly){relatedOnly=true}
            Action("全部 · ${catalog.size}",primary=!relatedOnly){relatedOnly=false}
        }
        if(rows.isEmpty()) Label("没有找到配置，可更换关键词或导入 DCP。")
        val state=rememberLazyListState()
        LaunchedEffect(rows){if(rows.isNotEmpty()) state.scrollToItem(0)}
        Box(Modifier.fillMaxWidth().weight(1f)){
            LazyColumn(state=state,verticalArrangement=Arrangement.spacedBy(4.dp)){
                items(rows,key={it.file.path}){p ->
                    Column(Modifier.fillMaxWidth().padding(end=10.dp).clip(shape).background(if(p==selected) mist else paper)
                        .clickable(enabled=p.unsupported==null) { choose(p) }.padding(10.dp)){
                        Label(p.displayName,14,if(p.unsupported==null) ink else subtle,true)
                        p.unsupported?.let { Label(it,12,subtle) }
                        Label((if(p.builtIn) "内置" else "已导入")+" · "+p.title+" · "+p.name,12,subtle)
                    }
                }
            }
            VerticalScrollbar(rememberScrollbarAdapter(state),Modifier.align(androidx.compose.ui.Alignment.CenterEnd).fillMaxHeight())
        }
        Action("取消",click=close)
    }
}

