package dev.naiquan

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3 as V
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class RiftApertureTest {
    private data class Piece(val p:V,val q:Quat,val scale:V)
    private fun yaw(t:Float)=Quat(0f,sin(t*.5f),0f,cos(t*.5f))

    @Test fun offCentreThrowLocksRimAndRoofToTheSamePlaneAndLeavesRoomOpen(){
        val frame=mutableMapOf<String,Piece>()
        val art=SurgeArt({name,_,p,q,d->frame[name]=Piece(p,q,d)},{_,_,_,_->})
        val x=V(1f,0f,0f)
        val rolled=V(cos(.098f),-sin(.098f),0f)
        val start=V(.4f,1.62f,.15f)
        for(won in listOf(false,true))for(size in listOf(.78f,1.16f)){
            val s=BossSurge(TrailBoss.RIFT,withRetreat=true)
            val heading=yaw(if(won).85f else -.54f)
            val chest=start+heading.rotateVector(V(0f,-.26f,-1.12f))
            val eye=start+heading.rotateVector(V(if(won)-.28f else .27f,-.13f,.10f))
            fun render(at:V,turn:Quat=heading){
                frame.clear()
                art.draw(s,at,chest,turn,size,null,null,null)
            }
            s.step(s.retreatDuration+s.windup,Controls())
            render(start)
            repeat(10){
                s.step(s.interval,if(won)Controls(leanSide=s.side,duck=s.side==0) else Controls())
            }
            assertEquals(won,s.passed)
            s.step(RiftTiming.CHARGE-.05f,Controls())
            render(eye)
            s.step(.18f,Controls())
            render(eye)
            val blade=frame.getValue("surge_cleave")
            val normal=blade.q.rotateVector(x)
            assertEquals(0f,V.dot(normal,blade.p-eye),.001f)
            assertEquals(0f,V.dot(normal,frame.getValue("surge_altar").p-eye),.001f)
            s.step(RiftTiming.STRIKE+.33f-s.finaleAge,Controls())
            render(eye)
            val fixed=frame.toMap()
            render(eye+V(.18f,.07f,0f),heading*yaw(.1f))
            for(suffix in listOf("l","r")){
                val rim=frame.getValue("surge_sever_"+suffix)
                val sky=frame.getValue("surge_night_"+suffix)
                val roof=frame.getValue("surge_altar_"+suffix)
                val n=rim.q.rotateVector(x)
                assertEquals(rim.p,sky.p)
                assertEquals(V.ONE,rim.scale)
                assertEquals(0f,V.dot(n,roof.p-eye),.001f)
                assertEquals(0f,V.dot(n,sky.p-eye),.001f)
                assertEquals(1f,V.dot(n,sky.q.rotateVector(rolled)),.001f)
                assertEquals(1f,V.dot(n,roof.q.rotateVector(rolled)),.001f)
                assertEquals(0f,(fixed.getValue("surge_sever_"+suffix).p-rim.p).length(),.001f)
            }
            s.step(.59f,Controls())
            while(!s.done){
                render(eye)
                assertTrue("No shell may reclose over passthrough: "+frame.keys,frame.isEmpty())
                s.step(.047f,Controls())
            }
            assertEquals(10,s.resolved)
            assertEquals(won,s.passed)
        }
    }
}
