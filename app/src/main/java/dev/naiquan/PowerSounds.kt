package dev.naiquan

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.util.Log
import com.pico.spatial.core.math.Vector3
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.sqrt

internal enum class PowerTone(val raw:Int,val gain:Float,val priority:Int){
    START(R.raw.ring_power_start,.44f,1),
    FULL(R.raw.ring_power_full,.81f,2),
    HEAVY(R.raw.ring_power_heavy,.77f,3),
    CHARGED(R.raw.ring_power_charged,.73f,3)
}

/** Separate from the arena's voice/effect pool so an impact can't be evicted
 * by a crowd, a combo and a coach firing together. Only the decoder callback
 * runs off the game thread. Never write a fight log from that callback. */
internal class PowerSounds(ctx:Context,private val report:(String)->Unit){
    // Two moving layers, a milestone, its optional gold accent and three
    // impact slots. Neither layer can evict a milestone or an impact.
    private val pool=SoundPool.Builder().setMaxStreams(7).setAudioAttributes(
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
    private val decoded=ConcurrentHashMap.newKeySet<Int>()
    init{
        pool.setOnLoadCompleteListener { _,id,status ->
            if(status==0)decoded.add(id)
            else Log.w("NaiPower","decode failed id=$id status=$status")
        }
    }
    private val ids=PowerTone.entries.map{pool.load(ctx,it.raw,1)}
    private val goldStart=pool.load(ctx,R.raw.ring_gold_charge,1)
    private val goldFull=pool.load(ctx,R.raw.ring_gold_ready,1)
    private val core=Layer(pool.load(ctx,R.raw.ring_power_core,1))
    private val glint=Layer(pool.load(ctx,R.raw.ring_power_glint,1))
    // Hits have their own handles. Opening a hand must never mute a blow
    // that just landed in the same input sample.
    private val streams=IntArray(8)
    private var cursor=0
    private val logAfter=LongArray(ids.size)
    private val lastResult=arrayOfNulls<String>(ids.size)
    private class Retry(val tone:PowerTone,val hand:Int,val hit:Int,val start:Long){
        var next=start+18L
    }
    private val retries=arrayOfNulls<Retry>(ids.size)
    var waiting=false
        private set
    private var owner=0
    private var progress=0f
    private var advancingAt=0L
    private var fast=false
    private var legendary=false
    private var bearing=0f
    private var near=1f
    private var mix=1f
    private var marker=0
    private var accent=0
    private var nextStart=0L
    private var nextFull=0L

    /** One finite voice per layer. Never restart a sample on a frame tick.
     * Rate is driven by measured progress, including the faster KO charge. */
    private inner class Layer(private val sample:Int){
        private var stream=0
        private var rate=0f
        private var left=0f
        private var right=0f
        private var retryAt=0L

        fun set(pitch:Float,gain:Float,pan:Float,stamp:Long){
            val l=gain*sqrt((1f-pan)*.5f)
            val r=gain*sqrt((1f+pan)*.5f)
            if(stream==0){
                if(stamp<retryAt || sample !in decoded)return
                stream=pool.play(sample,l,r,0,0,pitch)
                if(stream==0){retryAt=stamp+24L;return}
                left=l;right=r;rate=pitch
                return
            }
            if(abs(rate-pitch)>.003f){
                pool.setRate(stream,pitch)
                rate=pitch
            }
            if(abs(left-l)>.002f || abs(right-r)>.002f){
                pool.setVolume(stream,l,r)
                left=l;right=r
            }
        }

        fun stop(){
            if(stream!=0)pool.stop(stream)
            stream=0;retryAt=0L
        }
    }

    fun begin(){
        logAfter.fill(0L)
        lastResult.fill(null)
        nextStart=0L;nextFull=0L
    }

    /** Update once after input and speech arbitration. The source follows the
     * measured fist in head coordinates, even when it crosses the body.
     * Ears receive different gains. Range attenuates both layers, while a
     * lower or rearward fist loses more of its high-frequency detail. */
    fun charge(m:Motion,finishing:Boolean,gold:Boolean,stamp:Long,enabled:Boolean,mask:Float){
        val hand=m.chargeOwner
        if(hand==0){
            // A real release can follow the gold flash by a single frame.
            // The swell has already stopped. Let the confirmation ring into
            // that punch, but never into an open palm or a hand change.
            if(owner!=0 && progress>=.999f && m.headValid){
                val side=if(owner<0)1 else 2
                val closed=if(owner<0)m.leftClosed else m.rightClosed
                if(closed && (m.releaseMask and side)!=0)return
            }
            return cancelCharge()
        }
        val left=hand<0
        val p=if(left)m.leftCharge else m.rightCharge
        val point=if(left)m.left else m.right
        val closed=if(left)m.leftClosed else m.rightClosed
        if(!m.headValid || point==null || !closed || p<.055f || !p.isFinite())
            return cancelCharge()
        if(hand!=owner || fast!=finishing || p<progress-.015f)cancelCharge()
        when(m.chargeReason(left)){
            "charging","full" -> Unit
            // A repeated display frame may bridge real tracking samples.
            // It cannot start a tone, move its pitch or sustain it forever.
            "repeated","held","uncertain" -> if(owner==0)return
            else -> return cancelCharge()
        }
        if(p>=.999f && progress>=.999f)return
        val delta=point-m.head
        val distance=delta.length().coerceAtLeast(.09f)
        if(!distance.isFinite())return cancelCharge()
        val side=(Vector3.dot(delta,m.headRight)/distance).coerceIn(-1f,1f)
        val height=(Vector3.dot(delta,m.headUp)/distance).coerceIn(-1f,1f)
        val front=(Vector3.dot(delta,m.look)/distance).coerceIn(-1f,1f)
        val pan=side*.86f+hand*.10f
        bearing=if(owner==0)pan else bearing+(pan-bearing)*.45f
        near=(1.09f-.48f*distance).coerceIn(.68f,1f)
        mix=mask
        val newHold=owner==0
        val full=p>=.999f
        val completed=full && progress<.999f
        if(p>progress)advancingAt=stamp
        owner=hand;fast=finishing;legendary=gold;progress=p
        if(completed){
            stopSwell()
            if(stamp>=nextFull){
                nextFull=stamp+145L
                play(PowerTone.FULL,hand,0,stamp,enabled)
            }
        }
        if(full)return
        if(newHold && stamp>=nextStart){
            nextStart=stamp+135L
            play(PowerTone.START,hand,0,stamp,enabled)
        }
        if(!enabled)return
        // At 60–120 Hz this leaves ordinary repeats untouched. A frozen
        // sample fades quickly, then stays silent until progress resumes.
        val sustain=((120L-(stamp-advancingAt))/65f).coerceIn(0f,1f)
        if(sustain==0f){stopSwell();return}
        val t=p.coerceIn(0f,1f)
        val pitch=if(fast)1.02f+.98f*t else .82f+t*(.72f+.46f*t)
        val gain=near*mix*sustain
        val brightness=(.84f+.19f*front+.24f*height).coerceIn(.47f,1.18f)
        core.set(pitch,(.245f+.147f*t)*gain,bearing*.68f,stamp)
        glint.set(pitch,((if(fast).141f else .066f)+.19f*t*t)*brightness*gain,bearing,stamp)
    }

    private fun stopSwell(){
        core.stop();glint.stop()
        retries[PowerTone.START.ordinal]=null
        if(marker!=0)pool.stop(marker)
        if(accent!=0)pool.stop(accent)
        marker=0;accent=0
    }

    fun cancelCharge(){
        if(owner==0)return
        stopSwell()
        retries[PowerTone.FULL.ordinal]=null
        owner=0;progress=0f
    }

    fun play(tone:PowerTone,hand:Int,hit:Int,stamp:Long,enabled:Boolean){
        if(!enabled){
            record(tone,hand,hit,stamp,"muted")
            return
        }
        // A higher milestone supersedes this hand's pending startup sound.
        for(i in retries.indices){
            val r=retries[i] ?: continue
            if(r.hand==hand && r.hit==0)retries[i]=null
        }
        val slot=tone.ordinal
        retries[slot]=null
        if(!start(tone,hand,hit,stamp)){
            waiting=true
            retries[slot]=Retry(tone,hand,hit,stamp)
        }
    }

    fun tick(stamp:Long){
        waiting=false
        for(i in retries.indices){
            val r=retries[i] ?: continue
            if(stamp-r.start>100L){
                record(r.tone,r.hand,r.hit,stamp,if(ids[i] in decoded)"playFailed" else "notDecoded")
                retries[i]=null
            }else if(stamp>=r.next && start(r.tone,r.hand,r.hit,stamp))retries[i]=null
            else{
                if(stamp>=r.next)r.next=stamp+18L
                waiting=true
            }
        }
    }

    private fun start(tone:PowerTone,hand:Int,hit:Int,stamp:Long):Boolean{
        val id=ids[tone.ordinal]
        if(id !in decoded)return false
        val charging=tone==PowerTone.START || tone==PowerTone.FULL
        val gain=if(charging)tone.gain*(.74f+.26f*near)*(.57f+.43f*mix) else tone.gain
        val pan=if(charging)bearing*.48f else hand*.30f
        val l=gain*(1f-pan.coerceAtLeast(0f))
        val r=gain*(1f+pan.coerceAtMost(0f))
        val rate=if(charging && fast)1.13f else 1f
        val stream=pool.play(id,l,r,tone.priority,0,rate)
        if(stream==0)return false
        if(charging){
            marker=stream
            if(legendary){
                val gold=if(tone==PowerTone.FULL)goldFull else goldStart
                if(gold in decoded)accent=pool.play(gold,l*.40f,r*.40f,1,0,rate)
            }
        }else{
            if(streams[cursor]!=0)pool.stop(streams[cursor])
            streams[cursor]=stream
            cursor=(cursor+1)%streams.size
        }
        record(tone,hand,hit,stamp,"started",stream)
        return true
    }

    private fun record(tone:PowerTone,hand:Int,hit:Int,stamp:Long,result:String,stream:Int=0){
        val slot=tone.ordinal
        if(stamp<logAfter[slot] && lastResult[slot]==result)return
        logAfter[slot]=stamp+550L
        lastResult[slot]=result
        report("power=$tone hand=$hand hit=$hit result=$result stream=$stream")
    }

    fun stop(){
        cancelCharge()
        retries.fill(null)
        waiting=false
        for(i in streams.indices){
            if(streams[i]!=0)pool.stop(streams[i])
            streams[i]=0
        }
    }

    fun close(){
        pool.setOnLoadCompleteListener(null)
        pool.release()
        decoded.clear()
    }
}
