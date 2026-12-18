package dev.naiquan

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.NonSkippableComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** The order is driven by contacts. No music clock or stance selection.
 * Left/right on the two-beat routes are suggestions, not hit requirements. */
internal fun beatCount(track:Int)=if(track==2)3 else 2

internal fun beatName(track:Int,index:Int,step:Int,lastLeft:Boolean,previous:Punch?):String {
    val left=if(step<=0)index%2==0 else if((step-1-index)%2==0)lastLeft else !lastLeft
    val side=if(left)"左" else "右"
    return side+when(track){
        0 -> when{
            index>0 -> "上勾"
            step==0 -> "刺拳"
            previous==Punch.HOOK -> "摆拳"
            previous==Punch.JAB -> "刺拳"
            else -> "直拳"
        }
        1 -> if(index==0)"上勾" else "摆拳"
        2 -> "摆拳"
        else -> "直拳"
    }
}

// Fight mutates in place. Read each new cue on a HUD update, then let
// Compose skip drawing the row when none of its discrete fields changed.
@NonSkippableComposable
@Composable internal fun comboBeats(f:Fight,track:Int){
    comboBeatRow(track,f.comboStep,f.comboLastLeft,f.comboLastMotion,f.nextPunch,f.nextLeft)
}

@Composable private fun comboBeatRow(track:Int,step:Int,lastLeft:Boolean,previous:Punch?,next:Punch?,left:Boolean?){
    val count=beatCount(track)
    Row(Modifier.fillMaxWidth().height(38.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.Center){
        for(i in 0 until count){
            if(i!=0)Box(Modifier.width(23.dp),contentAlignment=Alignment.Center){
                label("›",22,if(i<=step)gold else sub,FontWeight.Black)
            }
            val active=i==step
            val done=i<step
            // The highlighted card uses the same live hand and punch as
            // the glove arrow and voice, including a redirected opener.
            val beat=if(active && next!=null){
                val side=when(left){true->"左";false->"右";null->""}
                side+if(next==Punch.UPPER)"上勾" else next.label
            }else beatName(track,i,step,lastLeft,previous)
            val color=when{active->gold;done->aqua;else->cloud}
            Box(Modifier.width(150.dp).height(36.dp)
                .background(if(active)gold else color.copy(alpha=if(done).15f else .07f),RoundedCornerShape(10.dp)),
                contentAlignment=Alignment.Center){
                label((if(done)"✓ " else "${i+1}  ")+beat,if(active)23 else 21,
                    if(active)ink else color,FontWeight.Black)
            }
        }
    }
}
