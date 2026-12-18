package dev.naiquan

import kotlin.math.*

/** Ground-plane coordinates in metres, fixed in world space for the bout.
 * Wall, doorway, unobserved gap and furniture are deliberately distinct. */
internal data class Footprint(val x:Float,val z:Float){
    operator fun plus(b:Footprint)=Footprint(x+b.x,z+b.z)
    operator fun minus(b:Footprint)=Footprint(x-b.x,z-b.z)
    operator fun times(n:Float)=Footprint(x*n,z*n)
    fun dot(b:Footprint)=x*b.x+z*b.z
    fun cross(b:Footprint)=x*b.z-z*b.x
    fun length()=sqrt(dot(this))
    fun unit()=this*(1f/length().coerceAtLeast(.0001f))
    fun turn()=Footprint(-z,x)
}
internal enum class LineType { WALL, OPENING, GAP, OBJECT, UNCERTAIN, FLOOR }
internal data class BoundaryEdge(val a:Footprint,val b:Footprint,val type:LineType,val height:Float=5f){
    val vector=b-a
    val length=vector.length()
    val center=(a+b)*.5f
    val tangent=vector.unit()
    val angle=atan2(-vector.z,vector.x)
    fun nearest(p:Footprint)=a+tangent*((p-a).dot(tangent).coerceIn(0f,length))
    fun distance(p:Footprint)=(p-nearest(p)).length()
    fun overlaps(p:Footprint,radius:Float):Boolean{
        val dx=p.x-a.x
        val dz=p.z-a.z
        val along=(dx*tangent.x+dz*tangent.z).coerceIn(0f,length)
        val x=dx-tangent.x*along
        val z=dz-tangent.z*along
        return x*x+z*z<radius*radius
    }
    fun ray(p:Footprint,dir:Footprint):Float {
        val denom=dir.cross(vector)
        if(abs(denom)<.000001f)return Float.POSITIVE_INFINITY
        val from=a-p
        val u=from.cross(dir)/denom
        val t=from.cross(vector)/denom
        return if(u in -.0001f..1.0001f && t>=0)t else Float.POSITIVE_INFINITY
    }
    /** First crossing of a swept circle, including the circular ends of a segment. */
    fun sweep(start:Footprint,dir:Footprint,radius:Float):Float{
        // A corner may need several probes per frame. Keep the same segment
        // and end-cap equations without allocating vectors for every ray.
        val ax=start.x-a.x
        val az=start.z-a.z
        val signed=az*tangent.x-ax*tangent.z
        val speed=(dir.z*tangent.x-dir.x*tangent.z)*(if(signed<0f)-1f else 1f)
        val delta=abs(signed)
        var best=Float.POSITIVE_INFINITY
        if(speed<-.0001f){
            val t=max(0f,(radius-delta)/speed)
            val u=(start.x+dir.x*t-a.x)*tangent.x+(start.z+dir.z*t-a.z)*tangent.z
            if(u in 0f..length)best=t
        }
        for(i in 0..1){
            val x=if(i==0)ax else start.x-b.x
            val z=if(i==0)az else start.z-b.z
            val d=x*dir.x+z*dir.z
            if(d>=0f)continue
            val disc=d*d-(x*x+z*z)+radius*radius
            if(disc>=0)best=min(best,max(0f,-d-sqrt(disc)))
        }
        return best
    }
}

internal class ArenaBoundary private constructor(
    val origin:Footprint,val borders:List<BoundaryEdge>,val items:List<BoundaryEdge>,
    val clearance:Float
) {
    val known=borders.count{it.type==LineType.WALL}
    val openings=borders.count{it.type==LineType.OPENING}
    val gaps=borders.count{it.type==LineType.GAP}
    fun needsAnchor(p:Footprint):Boolean =
        (gaps>0 || openings>0) && (p-origin).length()>.62f &&
            ((p-origin).length()>2.25f || borders.any{it.type!=LineType.WALL && it.distance(p)<1.55f})

    private var detourSide=0

    /** Keep the authored direction in open space, even during a close lean.
     * A retreat can slide into clear space up to 60 degrees to either side.
     * If it cannot fit there, keep an ordinary target in front of the player. */
    fun opponent(start:Footprint,wanted:Footprint,radius:Float,reach:Float,minRetreat:Float=0f):Footprint{
        val offset=wanted-start
        val requested=offset.length()
        val forward=if(requested>.001f)offset.unit() else Footprint(0f,-1f)
        val minimum=(radius+reach*.58f).coerceIn(.59f,.83f)
        val distance=max(minimum,requested)
        val retreat=min(distance,max(minimum,minRetreat))
        val close=min(minimum,max(.59f,radius+.10f))
        val insideRadius=(radius-.001f).coerceAtLeast(0f)
        val overlapping=borders.any{it.overlaps(start,insideRadius)}
        fun room(dir:Footprint):Float {
            val d=freeDistance(start,dir,distance,radius)
            // A ray parallel to a wall can start inside the swept radius.
            // Only accept it once the body itself has cleared that wall.
            if(overlapping){
                val point=start+dir*d
                if(borders.any{it.overlaps(point,insideRadius)})return -1f
            }
            return d
        }
        val direct=room(forward)
        if(direct>=retreat){
            detourSide=0
            return if(direct==requested)wanted else start+forward*direct
        }
        val right=forward.turn()
        var best=forward
        var space=direct
        var side=0
        val preferred=if(detourSide!=0)detourSide else if((origin-start).dot(right)<-.04f)-1 else 1
        for(i in 1..12){
            // A failed retreat should return to the same refined fighting
            // position as an ordinary approach, not a coarse side sample.
            if(i>4 && retreat>minimum)return opponent(start,wanted,radius,reach)
            if(i>6 && space>=min(close,max(.52f,radius+.10f)))break
            val needed=when{
                i<=4 -> retreat
                i<=6 -> minimum
                else -> close
            }
            val dir=angles[i*3]
            for(s in 0..1){
                val sign=if(s==0)preferred else -preferred
                val v=forward*dir.x+right*(dir.z*sign)
                val free=room(v)
                if(free>=needed){
                    // Refine the last blocked sector instead of jumping a full
                    // 15 degrees whenever the player moves a few millimetres.
                    var chosen=sign
                    var before=angles[(i-1)*3]
                    var open=v
                    var range=free
                    // At a symmetric corner, millimetres of head motion can
                    // otherwise flip between equally good left and right paths.
                    val sectorEnd=when{
                        needed>minimum->4
                        i<=6->6
                        else->12
                    }
                    if(s==1 && detourSide!=0 && i<sectorEnd){
                        val extra=angles[i*3+1]
                        val same=forward*extra.x+right*(extra.z*preferred)
                        val d=room(same)
                        if(d>=needed){
                            chosen=preferred
                            open=same
                            range=d
                            before=dir
                        }
                    }
                    var blocked=forward*before.x+right*(before.z*chosen)
                    repeat(4){
                        val middle=(blocked+open).unit()
                        val d=room(middle)
                        if(d>=needed){open=middle;range=d}else blocked=middle
                    }
                    detourSide=chosen
                    return start+open*range
                }
                if(free>space){space=free;best=v;side=sign}
            }
        }
        detourSide=side
        if(space>.001f)return start+best*space
        // In an enclosure narrower than the character no full-radius pose
        // exists. Keep its centre inside the measured ropes, never extend a
        // clipped ray through the wall just to satisfy the preferred range.
        space=0f
        for(i in 0..6){
            val axis=angles[i*3]
            for(s in 0..1){
                val v=forward*axis.x+right*(if(s==0)axis.z else -axis.z)
                val d=freeDistance(start,v,minimum,.04f)
                if(d>space){space=d;best=v}
                if(space>=minimum)return start+best*space
            }
        }
        return start+best*space
    }
    private fun freeDistance(start:Footprint,dir:Footprint,maximum:Float,radius:Float):Float {
        var free=maximum
        for(i in borders.indices){
            free=min(free,borders[i].sweep(start,dir,radius))
            if(free<=0f)break
        }
        return free
    }
    /** Furniture can affect room scale, but only the ring deflects the opponent. */
    fun limit(start:Footprint,target:Footprint,radius:Float):Footprint{
        val d=target-start
        val distance=d.length()
        if(distance<.001f)return target
        val dir=d.unit()
        val free=freeDistance(start,dir,distance,radius)
        return if(free==distance)target else start+dir*free
    }
    fun launch(start:Footprint,direction:Footprint,radius:Float,loft:Float):RingBounce {
        val dir=when{
            direction.length()>.0001f->direction.unit()
            (start-origin).length()>.0001f->(start-origin).unit()
            else->Footprint(0f,-1f)
        }
        var index=-1
        var far=Float.POSITIVE_INFINITY
        for(i in borders.indices){
            val d=borders[i].sweep(start,dir,radius)
            if(d<far){index=i;far=d}
        }
        if(!far.isFinite())far=1.1f
        val travel=far
        val contact=start+dir*travel
        val edge=borders.getOrNull(index)
        val point=edge?.nearest(contact)?:contact
        val normal=contact-point
        val inward=if(normal.length()>.0001f)normal.unit() else dir*(-1f)
        var reflected=dir-inward*(2f*dir.dot(inward))
        // At a corner the first reflection can point straight into the
        // adjacent rope. Resolve both normals but retain a single impact ID.
        for(i in borders.indices){
            val other=borders[i]
            if(i==index || !other.overlaps(contact,radius+.025f))continue
            val n=(contact-other.nearest(contact)).unit()
            val toward=reflected.dot(n)
            if(toward<-.001f)reflected-=n*(2f*toward)
        }
        if(reflected.dot(inward)<-.001f)reflected=dir*(-1f)
        val fraction=(.29f+.09f*travel).coerceIn(.29f,.53f)
        // A fighter already against a rope still recoils. This is a Bezier
        // control point, so its contribution peaks at half the distance.
        val length=(.4f*travel).coerceIn(.15f,.68f)
        var kick=limit(contact,contact+reflected*length,radius)
        if((kick-contact).length()<length*.35f){
            val reverse=limit(contact,contact-dir*length,radius)
            if((reverse-contact).length()>(kick-contact).length())kick=reverse
        }
        return RingBounce(start,contact,kick,point,index,fraction,loft)
    }
    companion object {
        private const val N=72
        val angles=List(N){ val a=it*6.283185f/N;Footprint(cos(a),sin(a)) }

        /** A traced or edited outline already has a winding and exact corners.
         * Casting rays from its origin would discard the far arm of an L. */
        fun custom(origin:Footprint,orderedEdges:List<BoundaryEdge>,objects:List<BoundaryEdge>):ArenaBoundary {
            var clearance=10f
            for(edge in orderedEdges)clearance=min(clearance,edge.distance(origin))
            for(edge in objects)clearance=min(clearance,(edge.distance(origin)-.085f).coerceAtLeast(0f))
            return ArenaBoundary(origin,orderedEdges,objects,clearance)
        }

        fun create(origin:Footprint,walls:List<BoundaryEdge>,objects:List<BoundaryEdge>,
                   floor:FloatArray?):ArenaBoundary {
            val hard=ArrayList<BoundaryEdge>()
            var clearance=10f
            val selected=IntArray(N){-1}
            val endpoints=Array(N){origin}
            for(i in 0 until N){
                val axis=angles[i]
                var range=Float.POSITIVE_INFINITY
                for(j in walls.indices){
                    val wall=walls[j]
                    val d=wall.ray(origin,axis)
                    val marked=walls.getOrNull(selected[i])?.type==LineType.OPENING
                    val margin=when {
                        wall.type==LineType.OPENING && !marked->.045f
                        marked && wall.type==LineType.WALL->-.045f
                        else->0f
                    }
                    if(d<range+margin){
                        selected[i]=j;range=d
                    }
                }
                val ground=floor?.get(i)?:1.15f
                if(selected[i]<0){
                    // Missing measurements affect the virtual ropes only.
                    range=if(floor==null)1.87f else min(ground,1.87f)
                }
                endpoints[i]=origin+axis*range
                var step=min(ground,range)
                for(e in objects)step=min(step,e.sweep(origin,axis,.085f))
                clearance=min(clearance,step)
            }
            // Group adjacent rays by physical wall. Intersect supporting lines
            // to restore real corners. Bridge discontinuities using marked gaps.
            var first=(0 until N).firstOrNull{selected[(it+N-1)%N]!=selected[it]}?:0
            val runs=ArrayList<BoundaryEdge>()
            var total=0
            while(total<N){
                val id=selected[first]
                var count=1
                while(total+count<N && selected[(first+count)%N]==id && (id>=0||count<6))count++
                val last=(first+count-1)%N
                fun edgeAt(i:Int,sign:Int):Footprint{
                    val p=endpoints[i]
                    if(id<0)return p
                    val wall=walls[id]
                    val toward=angles[(i+N+sign)%N]-angles[i]
                    val end=if(wall.vector.dot(toward)>0)wall.b else wall.a
                    val neighbor=(i+N+sign)%N
                    val next=endpoints[neighbor]
                    // At a grazing angle the last sample can fall metres short
                    // of a corner even when the two measured segments meet.
                    val adjacent=walls.getOrNull(selected[neighbor])
                    if(adjacent!=null && adjacent!==wall &&
                        ((adjacent.a-end).length()<.018f || (adjacent.b-end).length()<.018f))return end
                    return if((end-p).length()<.68f && (end-next).length()<.95f)end else p
                }
                val edge=BoundaryEdge(edgeAt(first,-1),edgeAt(last,1),walls.getOrNull(id)?.type?:LineType.GAP)
                if(edge.length>.015f)runs.add(edge)
                first=(first+count)%N;total+=count
            }
            for(i in runs.indices){
                val a=runs[i];val b=runs[(i+1)%runs.size]
                hard+=a
                if((b.a-a.b).length()>.018f)hard+=BoundaryEdge(a.b,b.a,
                    if(a.type==LineType.OPENING||b.type==LineType.OPENING) LineType.OPENING else LineType.GAP)
            }
            if(hard.size<3){
                hard.clear()
                for(i in 0..11)hard+=BoundaryEdge(origin+angles[i*6]*1.14f,origin+angles[(i*6+6)%N]*1.14f,LineType.GAP)
            }
            return ArenaBoundary(origin,hard,objects,clearance)
        }
    }
}
internal data class RingBounce(val source:Footprint,val contact:Footprint,val kick:Footprint,
                               val point:Footprint,val rail:Int,val at:Float,val loft:Float){
    private val arc=1.71f
    fun path(t:Float,home:Footprint):Footprint{
        if(t<at)return source+(contact-source)*(t/at)
        val phase=((t-at)/(1f-at)).coerceIn(0f,1f)
        // Leave the rope at the authored speed and settle without a final
        // horizontal snap, especially after a long flight across a large room.
        val u=phase+phase*phase*(1f-phase)
        val a=1f-u
        return contact*(a*a)+kick*(2f*a*u)+home*(u*u)
    }
    fun rise(t:Float)=if(t<=at)loft*sin(arc*(t/at).coerceAtLeast(0f))
        else loft*sin(arc)*sin(1.5707963f*((1f-t)/(1f-at)).coerceAtLeast(0f))
}
