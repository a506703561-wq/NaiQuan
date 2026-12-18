package dev.naiquan

import android.content.res.Resources
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

/** Each cast's PCM clips start at its boss-clock origin. Static playback lets
 * a restored track resume at an exact sample instead of replaying the line. */
internal class SurgeSoundtrack(private val attrs:AudioAttributes) : AutoCloseable {
    private class Stem(private val audio:AudioTrack, private val frames:Int) {
        private var running=false
        private var nextCheck=0
        private var volume=-1f
        private var failed=false
        val available get()=!failed

        fun seekOrPlay(position:Int,gain:Float,enabled:Boolean) {
            if(failed)return
            try {
                if(!enabled || position>=frames){
                    if(running)audio.pause()
                    running=false
                    return
                }
                if(running && position>=nextCheck){
                    // Ignore ordinary Android output latency. A long stall can
                    // leave audio ahead of the simulation's clamped delta time.
                    nextCheck=position+EchoTiming.RATE/5
                    if(abs(audio.playbackHeadPosition-position)>EchoTiming.RATE/8){
                        audio.pause()
                        running=false
                    }
                }
                if(volume!=gain){
                    audio.setVolume(gain)
                    volume=gain
                }
                if(!running){
                    check(audio.setPlaybackHeadPosition(position)==AudioTrack.SUCCESS)
                    audio.play()
                    running=true
                    nextCheck=position+EchoTiming.RATE/5
                }
            } catch(e:IllegalStateException) {
                failed=true
                runCatching { audio.pause() }
                Log.w("NaiQuan","Surge audio interrupted",e)
            }
        }
        fun close(){audio.release()}
    }

    private var song:Stem?=null
    private var line:Stem?=null
    private var finale:Stem?=null
    private var loaded:TrailBoss?=null
    private var owner:BossSurge?=null

    private suspend fun load(res:Resources,id:Int,channels:Int,seconds:Float):Stem? {
        // All prepared stems are PCM16 WAV with a fixed 44-byte header.
        val data=try {
            withContext(Dispatchers.IO){res.openRawResource(id).use { it.readBytes() }}
        } catch(e:java.io.IOException){
            Log.w("NaiQuan","Surge audio unavailable: $id",e)
            return null
        }
        val frames=EchoTiming.sample(seconds)
        val bytes=frames*channels*2
        if(data.size!=bytes+44 || String(data,36,4,Charsets.US_ASCII)!="data"){
            Log.w("NaiQuan","Unexpected PCM header or length for $id: ${data.size} bytes")
            return null
        }
        val format=AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(EchoTiming.RATE).setChannelMask(if(channels==1)
                AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO).build()
        var pending:AudioTrack?=null
        return try {
            val track=AudioTrack.Builder().setAudioAttributes(attrs).setAudioFormat(format)
                .setBufferSizeInBytes(bytes).setTransferMode(AudioTrack.MODE_STATIC).build()
            pending=track
            check(track.write(data,44,bytes)==bytes)
            Stem(track,frames)
        }catch(e:RuntimeException){
            pending?.release()
            Log.w("NaiQuan","Surge PCM unavailable: $id",e)
            null
        }
    }

    suspend fun prepare(res:Resources,kind:TrailBoss?) {
        if(kind==loaded && line?.available==true &&
            (kind!=TrailBoss.ECHO || song?.available==true) &&
            (kind!=TrailBoss.RIFT || (song?.available==true && finale?.available==true)))return
        close()
        when(kind){
            TrailBoss.ECHO->{
                song=load(res,R.raw.nq_echo_aizo,2,EchoTiming.MUSIC_SECONDS)
                line=load(res,R.raw.nq_echo_dialogue,1,2f)
            }
            TrailBoss.ORBIT->line=load(res,R.raw.nq_orbit_dialogue,1,OrbitTiming.IMPACT)
            TrailBoss.RIFT->{
                line=load(res,R.raw.nq_rift_dialogue,1,RiftMix.LINE_SECONDS)
                song=load(res,R.raw.nq_rift_score,1,RiftMix.SCORE_SECONDS)
                finale=load(res,R.raw.nq_rift_finale,1,RiftTiming.FINAL_DURATION)
            }
            null->return
        }
        loaded=kind
    }

    /** Return the arena music gain. Voice, effects and music are independent. */
    fun mix(cast:BossSurge?,active:Boolean,music:Boolean,voice:Boolean,effects:Boolean):Float {
        val s=cast?.takeIf{it.kind==loaded}
        if(owner!==s){
            pause()
            owner=s
        }
        if(s==null)return 1f
        val sample=EchoTiming.sample(s.age)
        if(s.kind==TrailBoss.RIFT){
            line?.seekOrPlay(sample,.84f,active && voice)
            val score=RiftMix.scoreSample(s,active && music)
            song?.seekOrPlay(score,.84f,score>=0)
            val position=RiftMix.finaleSample(s,active && effects)
            finale?.seekOrPlay(position,.92f,position>=0)
            return RiftMix.background(s,voice && line?.available==true,effects && finale?.available==true,
                music && song?.available==true)
        }
        if(s.kind==TrailBoss.ORBIT){
            line?.seekOrPlay(sample,.81f,active && voice)
            return OrbitMix.background(s,voice && line?.available==true)
        }
        val fade=EchoTiming.mix(s)
        song?.seekOrPlay(sample,.54f*fade,active && music)
        line?.seekOrPlay(sample,.50f,active && voice)
        return if(song?.available==true && music)1f-fade
            else if(voice && s.age<2f).16f else 1f
    }

    fun pause(){
        song?.seekOrPlay(0,0f,false)
        line?.seekOrPlay(0,0f,false)
        finale?.seekOrPlay(0,0f,false)
    }
    override fun close(){
        song?.close()
        line?.close()
        finale?.close()
        line=null
        song=null
        finale=null
        loaded=null
        owner=null
    }
}

/** The voice and score have the same clock and complementary fades at the
 * altar rise. Only the blade goes quiet before release. */
internal object RiftMix {
    const val LINE_SECONDS=7.95f
    const val SCORE_START=7f
    const val SCORE_SECONDS=17.55f
    fun scoreSample(s:BossSurge,enabled:Boolean):Int {
        if(!enabled)return -1
        val frame=EchoTiming.sample(s.age)-EchoTiming.sample(SCORE_START)
        return if(frame>=0 && frame<EchoTiming.sample(SCORE_SECONDS))frame else -1
    }

    fun finaleSample(s:BossSurge,enabled:Boolean):Int =
        if(enabled && s.splitting)EchoTiming.sample(s.finaleAge) else -1

    fun background(s:BossSurge,voiced:Boolean,effects:Boolean,scored:Boolean):Float {
        fun smooth(v:Float):Float {
            val x=v.coerceIn(0f,1f)
            return x*x*(3f-2f*x)
        }
        val voice=if(voiced).94f*smooth(s.age/.13f) else 0f
        val rise=smooth((s.age-SCORE_START)/(LINE_SECONDS-SCORE_START))
        if(scored){
            // Keep the arena out of all ten dodges. Crossfade it back under
            // the score's tail after the final impact, even on a failed run.
            val tail=smooth((s.age-(SCORE_START+SCORE_SECONDS-1.55f))/1.55f)
            return (1f-voice)*(1f-rise)+tail
        }
        val strike=if(effects && s.settling)
            minOf(s.finaleAge/.49f,(RiftTiming.FINAL_DURATION+.22f-s.finaleAge)/.67f).coerceIn(0f,1f)
            else 0f
        return 1f-maxOf(voice*(1f-rise),strike)
    }
}

/** Leave the quiet syllables clear. Restore the stage music gradually as
 * the first blast arrives rather than jumping in underneath the last word. */
internal object OrbitMix {
    fun background(s:BossSurge,voiced:Boolean):Float {
        if(!voiced)return 1f
        val lead=(s.age/.12f).coerceIn(0f,1f)
        val tail=(1f-s.releaseAge/.72f).coerceIn(0f,1f)
        return 1f-.89f*minOf(lead,tail)
    }
}
