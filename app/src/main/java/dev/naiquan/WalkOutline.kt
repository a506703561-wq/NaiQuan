package dev.naiquan

import kotlin.math.*

/** Build the outside of the area seen from the recorded walk. Every sample
 * contributes, including earlier rooms when the player doubles back. */
internal object WalkOutline {
    private const val LIMIT=32
    private const val RADIUS=1.38f
    private const val START=1.87f

    fun build(trail:List<Footprint>,walls:List<BoundaryEdge>,base:List<BoundaryEdge>):List<BoundaryEdge>{
        val path=trail.filter{it.finite()}
        val initial=bridgeGaps(base.filter{it.a.finite() && it.b.finite() && it.length>.005f},path.firstOrNull())
        val original=initial.map{it.a}
        val closed=initial.size in 3..128 && initial.indices.all{
            (initial[it].b-original[(it+1)%initial.size]).length()<.025f
        } && simple(original)
        if(path.isEmpty())return if(closed)initial else emptyList()
        val barriers=walls.filter{
            it.type in physical && it.length>.05f && it.a.finite() && it.b.finite()
        }.ifEmpty{initial.filter{it.type in physical}}
        val start=path.first()
        val room=closed && contains(original,start,true)
        // Avoid replacing a good survey with a noisy outline while standing
        // still. A newly measured interior wall must still trim a virtual ring.
        val surveyed=room && initial.all{it.type in physical}
        val intact=room && barriers.all{w->
            // A long partition can cut through the survey with its centre
            // outside the ring. Compare supporting lines instead.
            initial.any{e->e.type in physical && abs(e.tangent.cross(w.tangent))<.055f &&
                abs((e.center-w.a).cross(w.tangent))<.075f}
        }
        if(intact && initial.size<=LIMIT && (surveyed || path.all{(it-start).length()<.46f}) &&
            path.all{contains(original,it,true)} && barriers.none{it.type==LineType.OPENING &&
                initial.none{edge->edge.type==LineType.OPENING && edge.overlaps(it.center,.09f)}}){
            if(initial.indices.all{initial[it].b==original[(it+1)%initial.size]})return initial
            return initial.mapIndexed{i,e->BoundaryEdge(e.a,original[(i+1)%original.size],e.type,e.height)}
        }
        val seed=if(room)original else emptyList()
        val cover=Cover(path,barriers,seed,surveyed && intact)
        val raw=cover.trace()
        if(raw.size<3)return if(room)initial else emptyList()
        var tolerance=max(.092f,cover.step*1.12f)
        var best:List<BoundaryEdge>?=null
        // Keep corners at ordinary scale. Only increase tolerance for a long
        // or unusually intricate walk, preserving the sampled positions.
        repeat(10){
            val reduced=simplify(raw,tolerance)
            if(reduced.size in 3..96){
                val snapped=snap(reduced,barriers,cover.step)
                val loop=when{
                    valid(snapped,path)->snapped
                    valid(reduced,path)->reduced
                    else->null
                }
                if(loop!=null){
                    val result=label(loop,barriers)
                    if(result.size<=LIMIT)return result
                    if(result.size<(best?.size?:Int.MAX_VALUE))best=result
                }
            }
            tolerance*=1.36f
        }
        val exact=best?:label(simplify(raw,cover.step*.29f),barriers)
        return fitBudget(exact,path)
    }

    private val physical=setOf(LineType.WALL,LineType.OPENING)
    private fun Footprint.finite()=x.isFinite() && z.isFinite()

    /** A missed cluster of rays can leave a deep V in the middle of a wall.
     * Join short unmeasured gaps only when every intermediate vertex points
     * inward. Never replace a measured partition or doorway. */
    private fun bridgeGaps(base:List<BoundaryEdge>,origin:Footprint?):List<BoundaryEdge>{
        if(origin==null || base.size<4 || base.count{it.type==LineType.WALL}<2)return base
        val first=base.indexOfFirst{it.type==LineType.WALL}
        val out=ArrayList<BoundaryEdge>()
        fun at(i:Int)=base[(i+first)%base.size]
        var i=0
        var changed=false
        while(i<base.size){
            val left=at(i++)
            out.add(left)
            if(left.type!=LineType.WALL)continue
            var j=i
            while(j<base.size && at(j).type==LineType.GAP)j++
            val right=at(j)
            if(j-i<2 || right.type!=LineType.WALL)continue
            val a=left.b;val b=right.a
            val span=b-a
            if(span.length() !in .15f..2.65f)continue
            val axis=span.unit()
            val side=axis.cross(origin-a)
            if(abs(side)<.12f)continue
            val points=(i until j-1).map{at(it).b}
            val inward=points.map{axis.cross(it-a)*sign(side)}
            if(inward.min()<-.03f || inward.max()<.16f)continue
            val candidate=BoundaryEdge(a,b,LineType.GAP)
            if(base.any{it.type in physical && it!==left && it!==right &&
                    candidate.ray(it.a,it.tangent)<it.length-.001f})continue
            out.add(candidate)
            i=j;changed=true
        }
        return if(changed && valid(out.map{it.a},listOf(origin)))out else base
    }

    /** A bounded, world-aligned lattice represents the union of visible
     * disks. A disk stops at both walls and closed spans of doorways. The
     * other side is included only when the walk actually reaches it. */
    private class Cover(
        private val path:List<Footprint>,private val walls:List<BoundaryEdge>,
        private val seed:List<Footprint>,private val keepRoom:Boolean
    ){
        private val pad=if(keepRoom)START else 2.32f
        private val start=path.first()
        private val bounds=if(keepRoom)path+seed else path
        private val x0=bounds.minOf{it.x}-pad
        private val z0=bounds.minOf{it.z}-pad
        private val dx=bounds.maxOf{it.x}+pad-x0
        private val dz=bounds.maxOf{it.z}+pad-z0
        val step=max(.10f,ceil(max(dx,dz)/6f)*.025f)
        private val ox=floor(x0/step)*step-2f*step
        private val oz=floor(z0/step)*step-2f*step
        private val width=ceil(dx/step).toInt()+7
        private val height=ceil(dz/step).toInt()+7
        private val mask=BooleanArray(width*height)
        private val painted=BooleanArray(mask.size)
        private val near=ArrayList<BoundaryEdge>()
        private fun col(x:Float)=((x-ox)/step).roundToInt().coerceIn(1,width-2)
        private fun row(z:Float)=((z-oz)/step).roundToInt().coerceIn(1,height-2)

        private fun visible(p:Footprint,x:Float,z:Float):Boolean{
            val vx=x-p.x
            val vz=z-p.z
            for(i in near.indices){
                val wall=near[i]
                val d=vx*wall.vector.z-vz*wall.vector.x
                if(abs(d)<.000001f)continue
                val ax=wall.a.x-p.x
                val az=wall.a.z-p.z
                val t=(ax*wall.vector.z-az*wall.vector.x)/d
                if(t<=.0001f || t>=1f)continue
                val u=(ax*vz-az*vx)/d
                if(u>=-.001f && u<=1.001f)return false
            }
            return true
        }

        private fun disk(p:Footprint,radius:Float){
            val index=row(p.z)*width+col(p.x)
            if(painted[index])return
            painted[index]=true
            near.clear()
            for(w in walls)if(w.overlaps(p,radius+.02f))near+=w
            val max2=radius*radius
            for(j in row(p.z-radius)..row(p.z+radius)){
                val z=oz+j*step
                for(i in col(p.x-radius)..col(p.x+radius)){
                    val n=j*width+i
                    if(mask[n])continue
                    val x=ox+i*step
                    val dd=(x-p.x)*(x-p.x)+(z-p.z)*(z-p.z)
                    if(dd<=max2 && (dd<=step*step*1.5f || visible(p,x,z)))mask[n]=true
                }
            }
        }

        private fun includeStart(){
            if(seed.isEmpty()){
                disk(start,max(START,step*2f))
                return
            }
            near.addAll(walls)
            val minX=if(keepRoom)1 else col(start.x-pad)
            val maxX=if(keepRoom)width-2 else col(start.x+pad)
            val minZ=if(keepRoom)1 else row(start.z-pad)
            val maxZ=if(keepRoom)height-2 else row(start.z+pad)
            for(j in minZ..maxZ)for(i in minX..maxX){
                val x=ox+i*step
                val z=oz+j*step
                if(!keepRoom && hypot(x-start.x,z-start.z)>pad)continue
                if(contains(seed,Footprint(x,z)) && (keepRoom || visible(start,x,z)))mask[j*width+i]=true
            }
        }

        fun trace():List<Footprint>{
            includeStart()
            val r=max(RADIUS,step*2f)
            var last=start
            for(p in path){
                val delta=p-last
                // Normally .15 m apart. Bridge missing samples after a walk
                // has been compacted, keeping diagonal tracks connected.
                val count=ceil(delta.length()/max(.34f,step)).toInt()
                for(i in 1 until count)disk(last+delta*(i.toFloat()/count),r)
                disk(p,r)
                last=p
            }
            // Marching squares, with the occupied side on the left. Mid-edge
            // vertices keep diagonal contacts from creating crossing corners.
            val next=IntArray(mask.size*2){-1}
            for(j in 0 until height-1)for(i in 0 until width-1){
                val n=j*width+i
                val bits=(if(mask[n])1 else 0) or (if(mask[n+1])2 else 0) or
                    (if(mask[n+width+1])4 else 0) or (if(mask[n+width])8 else 0)
                val bottom=2*n
                val right=bottom+3
                val top=bottom+2*width
                val left=bottom+1
                when(bits){
                    1->next[bottom]=left
                    2->next[right]=bottom
                    3->next[right]=left
                    4->next[top]=right
                    5->{next[bottom]=right;next[top]=left}
                    6->next[top]=bottom
                    7->next[top]=left
                    8->next[left]=top
                    9->next[bottom]=top
                    10->{next[left]=bottom;next[right]=top}
                    11->next[right]=top
                    12->next[left]=right
                    13->next[bottom]=right
                    14->next[left]=bottom
                }
            }
            var best:List<Footprint> = emptyList()
            var largest=0f
            for(n in next.indices){
                if(next[n]<0)continue
                val loop=ArrayList<Footprint>()
                var k=n
                do{
                    val x=k/2%width+(if(k%2==0).5f else 0f)
                    val z=k/2/width+(if(k%2==1).5f else 0f)
                    loop+=Footprint(ox+x*step,oz+z*step)
                    val to=next[k]
                    next[k]=-1;k=to
                }while(k>=0 && k!=n)
                if(k!=n || loop.size<3)continue
                val area=twiceArea(loop)
                if(area>largest){largest=area;best=loop}
            }
            return best
        }
    }

    private fun twiceArea(p:List<Footprint>):Float{
        val origin=p.first()
        var sum=0f
        for(i in 1 until p.lastIndex)sum+=(p[i]-origin).cross(p[i+1]-origin)
        return sum
    }

    private fun contains(loop:List<Footprint>,p:Footprint,strict:Boolean=false):Boolean{
        var inside=false
        var a=loop.last()
        for(i in loop.indices){
            val b=loop[i]
            if(strict && p.x>=min(a.x,b.x)-.0005f && p.x<=max(a.x,b.x)+.0005f &&
                p.z>=min(a.z,b.z)-.0005f && p.z<=max(a.z,b.z)+.0005f){
                val side=(b.x-a.x)*(p.z-a.z)-(b.z-a.z)*(p.x-a.x)
                if(abs(side)<.0005f*(abs(b.x-a.x)+abs(b.z-a.z)))return false
            }
            if((a.z>p.z)!=(b.z>p.z) && p.x<(b.x-a.x)*(p.z-a.z)/(b.z-a.z)+a.x)inside=!inside
            a=b
        }
        return inside
    }

    private fun valid(loop:List<Footprint>,path:List<Footprint>)=
        simple(loop) && path.all{contains(loop,it,true)}

    private fun simple(loop:List<Footprint>):Boolean{
        if(loop.size<3 || abs(twiceArea(loop))<.05f)return false
        val n=loop.size
        for(i in loop.indices){
            val a=loop[i]
            val b=loop[(i+1)%n]
            val ab=b-a
            if(ab.length()<.012f)return false
            for(j in i+2 until n){
                if(i==0 && j==n-1)continue
                val c=loop[j]
                val d=loop[(j+1)%n]
                if(min(a.x,b.x)>max(c.x,d.x) || min(c.x,d.x)>max(a.x,b.x) ||
                    min(a.z,b.z)>max(c.z,d.z) || min(c.z,d.z)>max(a.z,b.z))continue
                if(ab.cross(c-a)*ab.cross(d-a)<=0f && (d-c).cross(a-c)*(d-c).cross(b-c)<=0f)return false
            }
        }
        return true
    }

    /** Pathological scans can have many nearly collinear fragments. First
     * join those. A corner may go only if the replacement remains simple
     * and still contains every recorded position. A real door is costly to
     * merge, even when two wall fragments overlap it. */
    private fun fitBudget(input:List<BoundaryEdge>,path:List<Footprint>):List<BoundaryEdge>{
        if(input.size<=LIMIT)return input
        val ring=input.toMutableList()
        // Bound the work on corrupt or exceptionally fragmented input.
        if(ring.size>128)return input
        while(ring.size>LIMIT){
            var remove=-1
            var lowest=Float.POSITIVE_INFINITY
            var type=LineType.GAP
            for(i in ring.indices){
                val a=ring[(i+ring.lastIndex)%ring.size]
                val b=ring[i]
                val span=b.b-a.a
                val length=span.length()
                if(length<.05f)continue
                val straight=abs(a.tangent.cross(b.tangent))<.002f && a.tangent.dot(b.tangent)>0f
                val door=a.type==LineType.OPENING || b.type==LineType.OPENING
                val cost=abs(span.cross(a.vector))+.01f*min(a.length,b.length)+
                    (if(door)30f else if(straight)0f else if(a.type==b.type).02f else .4f)
                if(cost>=lowest)continue
                if(!straight){
                    val loop=ring.mapIndexedNotNull{j,e->if(i==j)null else e.a}
                    if(!valid(loop,path))continue
                }
                lowest=cost
                remove=i
                type=when{
                    door->LineType.OPENING
                    !straight->LineType.GAP
                    a.length>=b.length->a.type
                    else->b.type
                }
            }
            if(remove<0)break
            val before=(remove+ring.lastIndex)%ring.size
            ring[before]=BoundaryEdge(ring[before].a,ring[remove].b,type)
            ring.removeAt(remove)
        }
        return ring
    }

    /** Ramer-Douglas-Peucker on the two arcs joining opposite extrema.
     * An explicit stack also handles long corridors with noisy edges. */
    private fun simplify(p:List<Footprint>,error:Float):List<Footprint>{
        val n=p.size
        val keep=BooleanArray(n)
        val stack=IntArray(2*n+2)
        var split=1
        var max2=0f
        for(i in 1 until n){
            val d=p[i]-p[0]
            if(d.dot(d)>max2){max2=d.dot(d);split=i}
        }
        var count=0
        fun push(a:Int,b:Int){
            keep[a]=true
            if(b>a+1){stack[count++]=a;stack[count++]=b}
        }
        push(0,split);push(split,n)
        while(count>0){
            val end=stack[--count]
            val start=stack[--count]
            val a=p[start]
            val v=p[end%n]-a
            val vv=v.dot(v).coerceAtLeast(.000001f)
            var far=error*error
            var cut=-1
            for(i in start+1 until end){
                val x=p[i].x-a.x
                val z=p[i].z-a.z
                val t=((x*v.x+z*v.z)/vv).coerceIn(0f,1f)
                val delta=(x-t*v.x)*(x-t*v.x)+(z-t*v.z)*(z-t*v.z)
                if(delta>far){far=delta;cut=i}
            }
            if(cut>=0){push(start,cut);push(cut,end)}
        }
        return p.filterIndexed{i,_->keep[i]}
    }

    /** Match an entire run to the supporting line of a nearby measured
     * wall. Do not pull across a parallel partition on the inside. */
    private fun snap(p:List<Footprint>,walls:List<BoundaryEdge>,step:Float):List<Footprint>{
        if(walls.isEmpty())return p
        val guides=arrayOfNulls<BoundaryEdge>(p.size)
        for(i in p.indices){
            val a=p[i]
            val b=p[(i+1)%p.size]
            val v=b-a
            val length=v.length()
            if(length<.21f)continue
            val u=v.unit()
            var score=Float.MAX_VALUE
            for(w in walls){
                val slope=abs(u.cross(w.tangent))
                if(slope>.24f)continue
                val t0=(w.a-a).dot(u)
                val t1=(w.b-a).dot(u)
                val shared=min(length,max(t0,t1))-max(0f,min(t0,t1))
                if(shared<min(.24f,length*.50f))continue
                val offset=u.cross((a+b)*.5f-w.center)
                if(offset< -max(.16f,step*1.6f) || offset>.68f)continue
                val distance=abs(offset)+slope*max(.8f,length*.65f)
                if(distance<score){guides[i]=w;score=distance}
            }
        }
        return p.mapIndexed{i,a->
            val prev=guides[(i+p.lastIndex)%p.size]
            val next=guides[i]
            val line=prev?:next?:return@mapIndexed a
            if(prev!=null && next!=null){
                val cross=prev.tangent.cross(next.tangent)
                if(abs(cross)>.25f){
                    val t=(next.a-prev.a).cross(next.tangent)/cross
                    val corner=prev.a+prev.tangent*t
                    if((corner-a).length()<.96f)return@mapIndexed corner
                }
            }
            val projected=line.a+line.tangent*((a-line.a).dot(line.tangent))
            if((projected-a).length()<.74f)projected else a
        }
    }

    /** Split a snapped run at measured endpoints. A doorway takes precedence
     * over a wall reported across the same span by a second observation. */
    private fun label(p:List<Footprint>,walls:List<BoundaryEdge>):List<BoundaryEdge>{
        val result=ArrayList<BoundaryEdge>()
        val cuts=FloatArray(2*walls.size+2)
        val aligned=ArrayList<BoundaryEdge>()
        for(i in p.indices){
            val a=p[i]
            val b=p[(i+1)%p.size]
            val u=(b-a).unit()
            val length=(b-a).length()
            var count=1
            cuts[0]=0f
            aligned.clear()
            for(w in walls){
                if(abs(u.cross(w.tangent))>.095f ||
                    abs((a-w.a).cross(w.tangent))>.085f || abs((b-w.a).cross(w.tangent))>.085f)continue
                val start=(w.a-a).dot(u).coerceIn(0f,length)
                val end=(w.b-a).dot(u).coerceIn(0f,length)
                if(abs(start-end)<.045f)continue
                aligned.add(w)
                if(start>.04f && start<length-.04f)cuts[count++]=start
                if(end>.04f && end<length-.04f)cuts[count++]=end
            }
            cuts[count++]=length
            cuts.sort(0,count)
            var from=a
            var last=0f
            var kind=LineType.GAP
            for(j in 1 until count){
                val t=cuts[j]
                if(j<count-1 && t-last<.035f)continue
                val mid=a+u*((last+t)*.5f)
                var tag=LineType.GAP
                for(w in aligned){
                    val depth=(mid-w.a).dot(w.tangent)
                    if(depth<-.01f || depth>w.length+.01f)continue
                    tag=w.type
                    if(tag==LineType.OPENING)break
                }
                if(last>0f && tag!=kind){
                    val at=a+u*last
                    result+=BoundaryEdge(from,at,kind)
                    from=at
                }
                kind=tag
                last=t
            }
            result+=BoundaryEdge(from,b,kind)
        }
        return result
    }
}
