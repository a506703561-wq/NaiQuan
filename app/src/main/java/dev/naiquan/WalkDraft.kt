package dev.naiquan

import kotlin.math.*
import java.util.concurrent.Executor
import java.util.concurrent.FutureTask

/** A map metre has the same size on either axis. Keep the fit stationary for
 * the whole drag, even if the selected corner becomes the new outermost point. */
internal class SurveyProjection(
    val center:Footprint,
    val right:Footprint,
    val scale:Float
){
    companion object {
        const val WIDTH=454f
        const val HEIGHT=308f
        fun fit(edges:List<BoundaryEdge>,at:Footprint,right:Footprint):SurveyProjection {
            val down=right.turn()
            var left=at.dot(right);var top=at.dot(down)
            var far=left;var bottom=top
            for(edge in edges){
                val x=edge.a.dot(right);val z=edge.a.dot(down)
                left=min(left,x);far=max(far,x);top=min(top,z);bottom=max(bottom,z)
            }
            val origin=right*((far+left)*.5f)+down*((bottom+top)*.5f)
            val scale=min((WIDTH-86f)/max(2f,far-left),(HEIGHT-78f)/max(2f,bottom-top))
            return SurveyProjection(origin,right,scale)
        }
    }
    private val down=right.turn()
    fun x(p:Footprint)=WIDTH*.5f+(p-center).dot(right)*scale
    fun y(p:Footprint)=HEIGHT*.5f+(p-center).dot(down)*scale
    fun point(x:Float,y:Float)=center+right*((x-.5f)*WIDTH/scale)+down*((y-.5f)*HEIGHT/scale)
}

/** Session-only walk samples. No positions, outlines or plane IDs are persisted. */
internal class WalkDraft(private val worker:Executor?=null,private val preview:(List<BoundaryEdge>)->Unit){
    private var pending:FutureTask<List<BoundaryEdge>>?=null
    private fun dropPreview(){
        pending?.cancel(false)
        pending=null
    }
    private val path=ArrayList<Footprint>()
    val trail:List<Footprint> get()=path
    private val surfaces=ArrayList<BoundaryEdge>()
    val walls:List<BoundaryEdge> get()=surfaces
    var edges:List<BoundaryEdge> = emptyList()
        private set
    private var auto:List<BoundaryEdge> = emptyList()
    private val history=ArrayDeque<List<BoundaryEdge>>()
    var player=Footprint(0f,0f)
        private set
    var heading=Footprint(0f,-1f)
        private set
    private var right=Footprint(1f,0f)
    var map=SurveyProjection.fit(emptyList(),player,right)
        private set
    private var start=player
    private var original:List<BoundaryEdge> = emptyList()
    private var manual=false
    private var dirty=false
    private var nextBuild=0f
    private var walked=false
    private var touched=false
    private var stride=.135f
    val gaze=GazeFence(this)
    var selected=-1
        private set
    var redraw:(()->Unit)?=null
    var corner=false
        private set
    val busy get()=selected>=0
    val active get()=walked || touched || busy
    val adjusted get()=manual || busy
    val canUndo get()=history.isNotEmpty() && !busy
    val lockedShape get()=walked || manual
    val area get()=abs(edges.sumOf { it.a.cross(it.b).toDouble() }*.5)
    fun reset(){
        gaze.clear()
        dropPreview()
        path.clear();surfaces.clear();history.clear()
        original=emptyList();edges=emptyList();auto=emptyList()
        selected=-1;manual=false;walked=false;touched=false;dirty=false
        nextBuild=0f;stride=.135f
    }
    fun observeWalls(update:List<BoundaryEdge>){
        dirty=true
        // Retain walls no longer in the current view. Replace refinements of
        // the same span, without closing a doorway between disjoint pieces.
        for(e in update){
            if(e.type!=LineType.WALL && e.type!=LineType.OPENING)continue
            val i=surfaces.indexOfFirst{ old ->
                old.type==e.type && abs(old.tangent.dot(e.tangent))>.996f &&
                    abs(old.tangent.cross(e.center-old.a))<.065f &&
                    (old.distance(e.center)<.07f || e.distance(old.center)<.07f)
            }
            if(i>=0){
                val old=surfaces[i]
                if(old==e)continue
                val a=(old.a-e.a).dot(e.tangent)
                val b=(old.b-e.a).dot(e.tangent)
                surfaces[i]=BoundaryEdge(e.a+e.tangent*min(0f,min(a,b)),
                    e.a+e.tangent*max(e.length,max(a,b)),e.type)
            }else{
                if(surfaces.size>=192)surfaces.removeAt(0)
                surfaces.add(e)
            }
        }
    }
    fun update(at:Footprint,look:Footprint,base:List<BoundaryEdge>,
               time:Float,force:Boolean=false){
        if(force)dropPreview()
        player=at
        if(look.length()>.05f)heading=look.unit()
        if(path.isEmpty())right=heading.turn()
        if(!adjusted && (path.isEmpty() || (path.last()-at).length()>=stride)){
            if(path.size>=1024){
                // Bound long scans, preserving endpoints and ordering.
                val keep=path.filterIndexed{i,_->i%2==0 || i==path.lastIndex}
                path.clear();path.addAll(keep);stride=min(.42f,stride*1.35f)
            }
            path.add(at)
            if((at-path.first()).length()>.24f)walked=true
            dirty=true
        }
        redraw?.invoke()
        if(adjusted)return
        // Only this thread publishes into the scene. At most one background
        // snapshot at a time. The final click always includes the last step.
        pending?.takeIf{it.isDone}?.let{ task ->
            pending=null
            auto=task.get().takeIf{it.size>=3}?:base
            publish(auto)
        }
        if(force || dirty && pending==null && time>=nextBuild){
            nextBuild=time+.25f
            dirty=false
            if(!force && worker!=null && edges.isNotEmpty()){
                val samples=path.toList()
                val fixed=surfaces.toList()
                val task=FutureTask<List<BoundaryEdge>>{WalkOutline.build(samples,fixed,base)}
                pending=task
                worker.execute(task)
                return
            }
            val result=WalkOutline.build(path,surfaces,base)
            auto=if(result.size>=3)result else base
            publish(auto)
        }
    }
    private fun publish(next:List<BoundaryEdge>){
        edges=next
        if(!busy)map=SurveyProjection.fit(next,player,right)
        preview(next)
        redraw?.invoke()
    }
    fun begin(x:Float,y:Float):Boolean{
        if(busy || edges.size<3 || x !in 0f..1f || y !in 0f..1f)return false
        val p=map.point(x,y)
        val vertex=edges.indices.minBy{(edges[it].a-p).length()}
        val line=edges.indices.minBy{edges[it].distance(p)}
        // Short ropes still have a draggable middle.
        val d=(edges[vertex].a-p).length()*map.scale
        val vertexHit=d<=min(21f,max(9f,edges[line].length*map.scale*.32f))
        if(!vertexHit && edges[line].distance(p)*map.scale>22f)return false
        return beginEdit(if(vertexHit)vertex else line,vertexHit,p)
    }
    internal fun beginEdit(index:Int,vertex:Boolean,p:Footprint):Boolean{
        if(busy || edges.size<3 || index !in edges.indices)return false
        if(pending!=null){dropPreview();dirty=true}
        corner=vertex
        selected=index
        start=p;original=edges;touched=true
        redraw?.invoke()
        return true
    }
    fun drag(x:Float,y:Float){
        if(!busy || gaze.dragging || !x.isFinite() || !y.isFinite())return
        val delta=map.point(x.coerceIn(0f,1f),y.coerceIn(0f,1f))-start
        moveEdit(delta,3.5f/map.scale)
    }
    internal fun moveEdit(delta:Footprint,threshold:Float):Boolean{
        if(!busy)return false
        val next=if(delta.length()<threshold)original else
            RingEdit.move(original,selected,corner,delta,player,surfaces,directGrip=gaze.dragging) ?: return false
        if(next!=edges)publish(next)
        return true
    }
    fun end(){
        if(!busy)return
        gaze.clear()
        selected=-1
        if(edges!=original){
            if(history.size>=24)history.removeAt(1)
            history.addLast(original)
            manual=true
        }
        original=emptyList()
        map=SurveyProjection.fit(edges,player,right)
        redraw?.invoke()
    }
    fun undo(){
        if(!canUndo)return
        gaze.clear()
        val last=history.removeLast()
        manual=last!=auto
        publish(last)
        if(!manual){dirty=true;nextBuild=0f}
    }
}
