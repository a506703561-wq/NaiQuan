package dev.naiquan

import android.content.res.AssetManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.DataInputStream
import kotlin.math.abs
import kotlin.math.max

/**
 * Read just the glTF header once per set load. The renderer is free to merge
 * materials and omit an entity's ModelComponent, so that component cannot
 * be the source of the exclusion footprint. All sets are flat, floor-pivoted
 * nodes with translation only, in metres (tools/scenery/decor_base.py).
 */
internal data class DecorBounds(val name:String,val halfX:Float,val halfZ:Float) {
    companion object {
        suspend fun read(assets:AssetManager,id:Int):List<DecorBounds> = withContext(Dispatchers.IO){
            val header=DataInputStream(assets.open("arena/decor$id.glb")).use { source->
                check(source.readInt()==0x676c5446 && Integer.reverseBytes(source.readInt())==2)
                val size=Integer.reverseBytes(source.readInt())
                val bytes=Integer.reverseBytes(source.readInt())
                check(bytes in 2..1_048_576 && size>=bytes+20 && source.readInt()==0x4a534f4e)
                ByteArray(bytes).also{source.readFully(it)}
            }
            val glb=JSONObject(String(header,Charsets.UTF_8))
            val entries=glb.getJSONArray("nodes")
            val meshes=glb.getJSONArray("meshes")
            val accessors=glb.getJSONArray("accessors")
            check(entries.length() in 1..64)
            List(entries.length()){i->
                val node=entries.getJSONObject(i)
                val name=node.getString("name")
                check(name=="Decor${id}_$i" && !node.has("children") && !node.has("matrix") &&
                    !node.has("rotation") && !node.has("scale"))
                val parts=meshes.getJSONObject(node.getInt("mesh")).getJSONArray("primitives")
                var halfX=0f
                var halfZ=0f
                check(parts.length()>0)
                for(j in 0 until parts.length()){
                    val index=parts.getJSONObject(j).getJSONObject("attributes").getInt("POSITION")
                    val points=accessors.getJSONObject(index)
                    for(key in arrayOf("min","max")){
                        val edge=points.getJSONArray(key)
                        halfX=max(halfX,abs(edge.getDouble(0).toFloat()))
                        halfZ=max(halfZ,abs(edge.getDouble(2).toFloat()))
                    }
                }
                check(halfX.isFinite() && halfZ.isFinite())
                DecorBounds(name,halfX+.005f,halfZ+.005f)
            }
        }
    }
}
