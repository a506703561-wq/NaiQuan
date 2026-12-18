package dev.naiquan

import android.content.Context
import android.content.res.AssetManager
import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelFormat
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3 as V
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.File
import java.io.InputStream
import java.io.SequenceInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPInputStream
import kotlin.math.*

/**
 * Load the normal, batched artwork and its detachable sectors from one GLB.
 * transition_assets.py stores the alternate header and the new geometry only.
 * The normal load path never creates files. A path-only GLB importer can reuse
 * its own cache entry until the APK changes.
 */
private suspend fun <T> joinSheet(assets:AssetManager,name:String,load:suspend(InputStream,Long)->T):T {
    DataInputStream(GZIPInputStream(assets.open("arena/$name.sweep"),32768)).use { patch->
        check(patch.readInt()==0x4e515331)
        val size=patch.readInt()
        val skip=patch.readInt()
        val bytes=patch.readInt()
        check(bytes in 28..1_048_576 && skip in 28 until size)
        val header=ByteArray(bytes)
        patch.readFully(header)
        val length=ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).getInt(8).toLong()
        DataInputStream(assets.open("arena/$name.glb")).use { source->
            check(source.available()==size && source.skipBytes(skip)==skip)
            val body=SequenceInputStream(source,patch)
            SequenceInputStream(ByteArrayInputStream(header),body).use { stream->
                return load(stream,length)
            }
        }
    }
}

internal class StageSheetLoader(private val context:Context) {
    private var pathOnly=false
    private suspend fun compatibilityFile(name:String):File=withContext(Dispatchers.IO) {
        val file=File(context.cacheDir,"nq-$name.glb")
        val changed=File(context.applicationInfo.sourceDir).lastModified()
        joinSheet(context.assets,name) { stream,length->
            if(file.length()!=length || file.lastModified()<changed){
                val temporary=File.createTempFile("nq-$name-",".part",context.cacheDir)
                try {
                    temporary.outputStream().buffered(65536).use { out->
                        check(stream.copyTo(out,65536)==length)
                    }
                    check(temporary.renameTo(file))
                }finally{
                    if(temporary.exists())temporary.delete()
                }
            }
            file
        }
    }

    suspend fun load(name:String):Entity {
        if(!pathOnly){
            var unclaimed:Entity?=null
            try {
                val model=withContext(Dispatchers.IO) {
                    joinSheet(context.assets,name) { stream,_->
                        Entity.loadSuspend(stream,ModelFormat.GLTF).also { unclaimed=it }
                    }
                }
                unclaimed=null
                return model
            } catch(e:CancellationException){
                throw e
            } catch(e:Exception) {
                Log.w("NaiQuanStage","Retrying $name with the GLB path importer",e)
                pathOnly=true
            } finally {
                unclaimed?.destroy()
            }
        }
        return try {
            Entity.loadSuspend(compatibilityFile(name))
        } catch(e:CancellationException){
            throw e
        } catch(e:Exception) {
            Log.w("NaiQuanStage","$name sectors unavailable, using the original painting",e)
            Entity.loadSuspend("asset://arena/$name.glb")
        }
    }
}

internal val Entity.stagePose:TransformComponent
    get()=requireNotNull(components[TransformComponent::class.java])
internal fun Entity.stageShow(value:Boolean){
    if(selfEnabled!=value)enabled=value
}
internal fun Entity.stageAt(p:V,q:Quat,k:Float=1f){
    val tr=stagePose
    tr.setPosition(p)
    tr.setQuaternion(q)
    tr.setScaleVector(V(k,k,k))
}
internal fun stageBank(a:Float)=Quat(0f,0f,sin(a*.5f),cos(a*.5f))
internal fun stageYaw(a:Float)=Quat(0f,sin(a*.5f),0f,cos(a*.5f))
internal fun soften(raw:Float):Float {
    val x=raw.coerceIn(0f,1f)
    return x*x*(3f-2f*x)
}

/** Only non-null during the transition. Coordinates of a sweep are fixed in the room. */
internal class StageWave(
    val kind:Kind, val progress:Float, val focus:V, val origin:V, val orientation:Quat,
    val stretch:Float
) {
    enum class Kind { RISE, FALL, RIPPLE, SHATTER }
    val arriving get()=kind==Kind.RISE
    val broken get()=kind==Kind.SHATTER
    fun distance(pivot:V,scale:Float=1f):Float {
        val mark=origin+orientation.rotateVector(pivot)
        // Wave delays are authored in each layer's unscaled metres.
        val dx=origin.x+(focus.x-origin.x)/scale-mark.x
        val dz=origin.z+(focus.z-origin.z)/scale-mark.z
        return sqrt(dx*dx+dz*dz)
    }
}

internal class StageSweep(
    val root:Entity, val pieces:Array<Piece>
) {
    class Piece(private val id:Int, private val node:Entity) {
        private val transform=node.stagePose
        private val home=transform.position
        private val tier=id/8
        private val direction=if(id%2==0)1f else -1f
        private val noise=(id*17%31)/31f
        // Native glTF loaders may expose the materials on primitive children.
        // Resolve the handles only while preloading, never during play.
        private val materials=buildList<Material> {
            fun collect(n:Entity){
                n.components[ModelComponent::class.java]?.materials?.forEach {
                    if(it is UnlitMaterial || it is PhysicallyBasedMaterial)add(it)
                }
                for(child in n.getChildren())collect(child)
            }
            runCatching{collect(node)}
        }
        private var canFade=materials.isNotEmpty()
        private var lastAlpha=-1f
        private var wasBroken=false
        private fun applyOpacity(value:Float) {
            if(!canFade)return
            try {
                for(m in materials)when(m){
                    is UnlitMaterial -> m.setOpacity(value)
                    is PhysicallyBasedMaterial -> m.setOpacity(value)
                    else -> Unit
                }
            }catch(e:Exception) {
                // Use actual geometric separation if an importer locks its materials.
                canFade=false
            }
        }

        fun animate(wave:StageWave) {
            // Amplify the distance from the point of impact. The deck travels
            // first on a landing. A shattering rim breaks at eye level first.
            val delay=when(wave.kind){
                StageWave.Kind.RIPPLE ->
                    (wave.distance(home,wave.stretch)*.046f + tier*.046f).coerceAtMost(.63f)
                StageWave.Kind.SHATTER ->
                    (.066f+wave.distance(home,wave.stretch)*.029f +
                        when(tier){0->.35f;1->.224f;2->0f;else->.097f} +noise*.077f).coerceAtMost(.62f)
                StageWave.Kind.RISE,StageWave.Kind.FALL ->{
                    val row=if(wave.arriving) tier else 3-tier
                    row*.117f + min(id%8,8-id%8)*.041f+noise*.077f
                }
            }
            val part=soften((wave.progress-delay)/.36f)
            val opacity=if(wave.arriving)part else 1f-part
            if(opacity==lastAlpha && wasBroken==wave.broken)return
            wasBroken=wave.broken
            lastAlpha=opacity
            node.stageShow(opacity>.001f)
            if(opacity<=.001f)return
            applyOpacity(opacity)
            val away=1f-opacity
            val k=when{
                wave.broken -> 1f-away*(.47f+noise*.51f)
                canFade -> 1f
                else -> max(.001f,opacity)
            }
            if(wave.broken){
                val out=away*(.18f+.21f*noise)
                transform.setPosition(home+V(home.x*out,direction*.84f*away+away*away*2.7f,home.z*out))
                transform.setQuaternion(stageBank(direction*away*(.13f+noise*.46f))*stageYaw(away*.39f))
            }else{
                // No head-locked rotation, scaling or sliding of the horizon.
                transform.setPosition(home)
                transform.setQuaternion(stageBank(0f))
            }
            transform.setScaleVector(V(k,k,k))
        }
    }
    fun display(wave:StageWave?) {
        root.stageShow(wave!=null)
        if(wave!=null) for(p in pieces)p.animate(wave)
    }

    companion object {
        fun find(parent:Entity,id:Int):StageSweep? {
            val pieces=ArrayList<Piece>(32)
            for(i in 0..31) {
                val node=parent.findEntity("W"+id+"_"+i) ?: continue
                pieces.add(Piece(i,node))
            }
            return if(pieces.isEmpty())null else StageSweep(parent,pieces.toTypedArray())
        }
    }
}

