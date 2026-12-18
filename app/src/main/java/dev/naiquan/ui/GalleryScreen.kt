package dev.naiquan.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.naiquan.*
import dev.naiquan.domain.model.InspectionAngle

@Composable internal fun ControlsUi.GalleryScreen(left:Boolean) {
    val gallery=viewModel<GalleryViewModel>(viewModelStoreOwner=g)
    val state by gallery.state.collectAsStateWithLifecycle()
    val id=state.form
    val bout=remember(id){sparringBout(id)}
    if(left){
        // The fixed comparison mesh is always the green-eyed original.
        portrait(if(state.source)1 else id,114)
        if(state.source){
            title("本体原型","Coffey")
            label("换一只就回到战斗形态",20,sub)
        }else{
            title(names[id],"图鉴 "+number(id))
            val spot=when{
                bout.armor>0->"先破"+bout.base.label+"护甲"
                bout.id==21->"茈的弱点在"+bout.base.label
                else->"弱点在"+bout.base.label
            }
            label("第 ${bout.id} 关 · $spot",20,gold)
        }
        key("上一只"){gallery.send(GalleryEvent.ChangeForm(-1))}
        key("下一只",true){gallery.send(GalleryEvent.ChangeForm(1))}
        label("当前视角 · "+state.angle.label,20,sub)
        key("转到"+state.nextAngle.label+"  ›"){gallery.send(GalleryEvent.ChangeAngle)}
        key(if(state.source)"回到拳架" else "对照原模型"){gallery.send(GalleryEvent.Compare)}
        label(when{
            state.source->"对照时保留当前视角"
            state.angle==InspectionAngle.FRONT->"左边换形态，右边试打"
            state.part==Part.LEFT || state.part==Part.RIGHT->"转回正面看两侧腹"
            state.angle==InspectionAngle.THREE_QUARTER->"从斜侧看受击处的凹陷"
            else->"从侧面看"+state.part.label+"回弹"
        },19,aqua)
    }else if(state.source){
        headline(0,280,88)
        title("原型对照",number(id)+" · "+names[id])
        label("原模型保留站姿和贴图",20,sub)
        label("左边可转动，回到拳架可试打",20,aqua)
        key("回到"+names[id]+"拳架",true){gallery.send(GalleryEvent.Compare)}
        home()
    }else{
        title("试打演示",if(state.slow)"慢放 0.25×" else "原速 1×")
        label(if(state.slow)"再点轻拳或重拳，慢看回弹" else "点按看演示，不用挥拳",20,aqua)
        key("轻拳  ·  "+state.part.label){g.arena.preview(state.part,false)}
        key("重拳  ·  "+state.part.label,true){g.arena.preview(state.part,true)}
        key("换到"+state.nextPart.label+"  ›"){gallery.send(GalleryEvent.ChangePart)}
        key("侧腹连击  ·  左右各两拳"){g.arena.previewCombo()}
        key(if(state.slow)"切回原速" else "四倍慢放"){gallery.send(GalleryEvent.ToggleSpeed)}
        // Practice holds the first stance of stage 21 because health is fixed.
        label(if(bout.id==21)"本关陪练对手固定为「赫」" else "进入陪练，自己出拳",19,sub)
        Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){
            key("自由陪练",width=148){g.chooseSparring(id)}
            key("返回大厅",width=148){g.home()}
        }
    }
}
