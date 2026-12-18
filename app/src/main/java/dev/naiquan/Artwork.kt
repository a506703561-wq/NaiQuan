package dev.naiquan

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Artwork is packaged unscaled. Read each atlas once, never decode it per animation tick. */
internal object ArtBook {
    private val atlases=object:LruCache<Int,Bitmap>(40*1024*1024){
        override fun sizeOf(key:Int,value:Bitmap)=value.allocationByteCount
    }
    fun peek(id:Int):Bitmap?=atlases.get(id)

    @Synchronized private fun read(res:Resources,id:Int):Bitmap {
        peek(id)?.let{return it}
        val opts=BitmapFactory.Options().apply{
            inScaled=false
            inMutable=id==R.drawable.ink_roster
            inSampleSize=when(id){
                R.drawable.ink_venue1,R.drawable.ink_venue2,R.drawable.ink_venue3,R.drawable.ink_venue4->4
                R.drawable.ink_sheet,R.drawable.ink_ribbons->1
                else->2
            }
        }
        val art=checkNotNull(BitmapFactory.decodeResource(res,id,opts))
        if(id==R.drawable.ink_roster)drawRosterEyes(art)
        atlases.put(id,art)
        return art
    }
    // Compose the eye layer before caching. All consumers (gallery, selection,
    // fight HUD, pause) draw the same portrait and never see a white first frame.
    private fun drawRosterEyes(atlas:Bitmap) {
        val canvas=Canvas(atlas)
        canvas.scale(atlas.width/1448f,atlas.height/1086f)
        val paint=Paint(Paint.ANTI_ALIAS_FLAG)
        val jade=RadialGradient(-.16f,-.28f,1.28f,
            intArrayOf(0xffefff97.toInt(),0xffa1dc50.toInt(),0xff528930.toInt(),0xff263c20.toInt()),
            floatArrayOf(0f,.58f,.85f,1f),Shader.TileMode.CLAMP)
        fun iris(form:Int,x:Float,y:Float,rx:Float,ry:Float,angle:Float,look:Float){
            canvas.save()
            canvas.translate((form-1)%4*362+x,(form-1)/4*362+y)
            canvas.rotate(angle)
            canvas.scale(rx,ry)
            paint.color=0xff11141e.toInt()
            canvas.drawCircle(0f,0f,1.06f,paint)
            paint.shader=jade
            canvas.drawCircle(0f,0f,.94f,paint)
            paint.shader=null
            paint.color=0xff0c1018.toInt()
            canvas.drawCircle(look,-.01f,.55f,paint)
            paint.color=0xfffffbe4.toInt()
            canvas.drawCircle(look-.19f,-.23f,.136f,paint)
            canvas.restore()
        }
        iris(6,213.5f,72.6f,20f,18.9f,-15f,.04f)
        iris(6,294.2f,87.8f,12.6f,18.9f,-20f,.14f)
        iris(11,165.6f,77.8f,21.1f,15.3f,-14f,.12f)
        iris(11,253.7f,94.8f,10.8f,17.9f,-30f,.08f)
    }
    suspend fun load(res:Resources,id:Int)=withContext(Dispatchers.IO){read(res,id)}
    suspend fun prepare(res:Resources){
        for(id in intArrayOf(R.drawable.ink_marquee,R.drawable.ink_sheet,R.drawable.ink_straps,
            R.drawable.ink_wings,R.drawable.ink_icons,R.drawable.ink_ribbons,R.drawable.ink_gear,
            R.drawable.ink_roster,R.drawable.ink_hud,R.drawable.ink_calls)) load(res,id)
        android.util.Log.i("NaiQuan","UI art ready, ${atlases.snapshot().size} atlases")
    }
}

@Composable internal fun artSlice(id:Int,left:Float,top:Float,right:Float,bottom:Float,modifier:Modifier,
                                  colorFilter:ColorFilter?=null){
    val res=LocalContext.current.resources
    var source by remember(id){mutableStateOf(ArtBook.peek(id))}
    if(source==null)LaunchedEffect(id){source=ArtBook.load(res,id)}
    val bmp=source
    if(bmp==null){Box(modifier);return}
    // Keep the atlas as the image source when a coach frame or a badge changes.
    // The painter has the same intrinsic size as the selected pixel rectangle.
    val atlas=remember(bmp){bmp.asImageBitmap()}
    val frame=remember(atlas,left,top,right,bottom){
        val x=(left*bmp.width).roundToInt().coerceIn(0,bmp.width-1)
        val y=(top*bmp.height).roundToInt().coerceIn(0,bmp.height-1)
        val endX=(right*bmp.width).roundToInt().coerceIn(x+1,bmp.width)
        val endY=(bottom*bmp.height).roundToInt().coerceIn(y+1,bmp.height)
        BitmapPainter(atlas,IntOffset(x,y),IntSize(endX-x,endY-y))
    }
    Image(frame,null,modifier,contentScale=ContentScale.FillBounds,colorFilter=colorFilter)
}
@Composable internal fun artwork(id:Int,modifier:Modifier)=artSlice(id,0f,0f,1f,1f,modifier)
@Composable internal fun cell(id:Int,n:Int,nx:Int,ny:Int,modifier:Modifier,trim:Float=.01f){
    val x=n%nx;val y=n/nx
    artSlice(id,(x+trim)/nx,(y+trim)/ny,(x+1-trim)/nx,(y+1-trim)/ny,modifier)
}
@Composable internal fun portrait(form:Int,sz:Int,modifier:Modifier=Modifier){
    cell(R.drawable.ink_roster,form.coerceIn(1,12)-1,4,3,modifier.size(sz.dp))
}
@Composable internal fun rivalPortrait(form:Int,boss:TrailBoss?,sz:Int){
    if(boss==null)portrait(form,sz)
    else cell(R.drawable.trail_profiles,boss.ordinal,3,1,Modifier.size(sz.dp))
}
@Composable internal fun badge(n:Int,size:Int=40){
    cell(R.drawable.ink_icons,n,4,4,Modifier.size(size.dp))
}
@Composable internal fun callout(n:Int,width:Int){
    cell(R.drawable.ink_calls,n,2,3,Modifier.size(width.dp,(width*2/3).dp),.008f)
}
@Composable internal fun headline(n:Int,w:Int,h:Int){
    cell(R.drawable.ink_headliners,n,1,4,Modifier.size(w.dp,h.dp))
}
@Composable internal fun strap(n:Int,modifier:Modifier){
    val top=when(n){0->30;1->273;2->525;3->778;else->1024}
    val bottom=when(n){0->268;1->519;2->771;3->1017;else->1254}
    artSlice(R.drawable.ink_straps,0f,top/1254f,1f,bottom/1254f,modifier)
}
@Composable internal fun ribbon(n:Int,modifier:Modifier){
    val top=when(n){0->0;1->346;else->677}
    val end=when(n){0->333;1->668;else->1024}
    artSlice(R.drawable.ink_ribbons,0f,top/1024f,1f,end/1024f,modifier)
}
