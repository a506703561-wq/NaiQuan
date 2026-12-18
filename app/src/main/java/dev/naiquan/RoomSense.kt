package dev.naiquan

import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.lifecycle.Cancellable
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.sense.base.AnchorUpdate
import com.pico.spatial.sense.base.TrackingState
import com.pico.spatial.sense.plane.PlaneAnchor
import com.pico.spatial.sense.plane.PlaneOrientation
import com.pico.spatial.sense.plane.PlaneTrackingManager
import java.util.UUID
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class RoomHit(val plane: RoomPlane, val point: Vector3, val normal: Vector3, val distance: Float)

/** A measured footprint in world-local metres. The SDK's semantic and orientation names are preserved. */
class RoomPlane internal constructor(
    val id: UUID,
    val kind: String,
    val orientation: String,
    val center: Vector3,
    val normal: Vector3,
    val u: Vector3,
    val v: Vector3,
    val width: Float,
    val height: Float,
    private val origin: Vector3,
    private val xy: FloatArray,
    private val indices: IntArray,
) {
    // Immutable, session-scoped geometry. Reuse it across the scan's samples.
    internal val vertices:List<Vector3> by lazy(LazyThreadSafetyMode.NONE){
        List(xy.size/2){origin+u*xy[2*it]+v*xy[2*it+1]}
    }
    // Use measured triangle area rather than the bounding rectangle of a
    // fragment, which can be very large for a thin diagonal strip.
    internal val area:Float by lazy(LazyThreadSafetyMode.NONE){
        var sum=0f
        for(i in indices.indices step 3){
            val a=indices[i]*2;val b=indices[i+1]*2;val c=indices[i+2]*2
            sum+=abs((xy[b]-xy[a])*(xy[c+1]-xy[a+1])-(xy[c]-xy[a])*(xy[b+1]-xy[a+1]))
        }
        sum*.5f
    }
    private val floorShape by lazy(LazyThreadSafetyMode.NONE){
        val open=mutableSetOf<Long>()
        for(i in indices.indices){
            val a=indices[i];val b=indices[if(i%3==2)i-2 else i+1]
            val key=(minOf(a,b).toLong() shl 32) or maxOf(a,b).toLong()
            if(!open.add(key))open.remove(key)
        }
        val edges=open.mapNotNull{
            val a=vertices[(it shr 32).toInt()]
            val b=vertices[it.toInt()]
            BoundaryEdge(Footprint(a.x,a.z),Footprint(b.x,b.z),LineType.FLOOR).takeIf{e->e.length>.002f}
        }
        if(kind=="FLOOR" && area>=.8f)closeTinyHoles(edges) else FloorShape(edges,emptyList())
    }
    internal val outline get()=floorShape.outline
    internal fun coversBounds(point:Vector3):Boolean{
        val d=point-origin
        return abs(Vector3.dot(d,u))<=width*.5f+.0001f && abs(Vector3.dot(d,v))<=height*.5f+.0001f
    }
    internal fun supports(point:Vector3):Boolean {
        if(contains(point))return true
        val p=Footprint(point.x,point.z)
        return floorShape.filled.any{insideLoop(it,p)}
    }
    /** Tests the actual triangulated area. A point can be up to 1 cm off the measured plane. */
    fun contains(point: Vector3): Boolean {
        val d = point - origin
        if (abs(Vector3.dot(d, normal)) > .01f) return false
        val x = Vector3.dot(d, u)
        val y = Vector3.dot(d, v)
        if (abs(x) > width * .5f + .0001f || abs(y) > height * .5f + .0001f) return false
        for (i in indices.indices step 3) {
            val a = 2 * indices[i]
            val b = 2 * indices[i + 1]
            val c = 2 * indices[i + 2]
            val abx = xy[b] - xy[a]
            val aby = xy[b + 1] - xy[a + 1]
            val acx = xy[c] - xy[a]
            val acy = xy[c + 1] - xy[a + 1]
            val area = abx * acy - aby * acx
            if (abs(area) < 1e-9f) continue
            val px = x - xy[a]
            val py = y - xy[a + 1]
            val s = (px * acy - py * acx) / area
            val t = (abx * py - aby * px) / area
            if (s >= -.0001f && t >= -.0001f && s + t <= 1.0001f) return true
        }
        return false
    }
}

private data class FloorShape(val outline:List<BoundaryEdge>,val filled:List<List<BoundaryEdge>>)

private fun insideLoop(edges:List<BoundaryEdge>,p:Footprint):Boolean {
    var inside=false
    for(e in edges){
        val a=e.a;val b=e.b
        if((a.z>p.z)!=(b.z>p.z) && p.x<a.x+(b.x-a.x)*(p.z-a.z)/(b.z-a.z))inside=!inside
    }
    return inside
}

/** Only bridge small, fully enclosed occlusions in a labelled floor. A notch
 * connected to the perimeter, a separate island, and an open edge all survive. */
private fun closeTinyHoles(edges:List<BoundaryEdge>):FloorShape{
    val links=mutableMapOf<Footprint,MutableList<Int>>()
    for((i,e) in edges.withIndex()){
        links.getOrPut(e.a){mutableListOf()}.add(i)
        links.getOrPut(e.b){mutableListOf()}.add(i)
    }
    val seen=BooleanArray(edges.size)
    val loops=mutableListOf<List<BoundaryEdge>>()
    for(start in edges.indices){
        if(seen[start])continue
        val queue=ArrayDeque<Int>()
        val loop=mutableListOf<BoundaryEdge>()
        seen[start]=true;queue.add(start)
        var closed=true
        while(queue.isNotEmpty()){
            val edge=edges[queue.removeFirst()]
            loop+=edge
            for(end in listOf(edge.a,edge.b)){
                val neighbours=links.getValue(end)
                if(neighbours.size!=2)closed=false
                for(i in neighbours)if(!seen[i]){seen[i]=true;queue.add(i)}
            }
        }
        if(!closed || loop.size<3)return FloorShape(edges,emptyList())
        loops.add(loop)
    }
    if(loops.size<=1)return FloorShape(edges,emptyList())
    val filled=loops.filter{loop->
        val points=loop.flatMap{listOf(it.a,it.b)}
        points.maxOf{it.x}-points.minOf{it.x}<=.34f &&
            points.maxOf{it.z}-points.minOf{it.z}<=.34f &&
            loop.sumOf{it.length.toDouble()}<=1.36 &&
            loops.count{it!==loop && insideLoop(it,points.first())}%2==1
    }
    return FloorShape(loops.filterNot{it in filled}.flatten(),filled)
}

/** Select the supporting floor directly. A nearest downward ray may stop
 * on a shoe or a table, and the image underneath may have a small hole. */
internal fun roomFloor(planes:List<RoomPlane>,head:Vector3,height:Float):RoomHit?{
    var best:RoomHit?=null
    var unresolvedEdge=false
    var grade=Float.NEGATIVE_INFINITY
    for(p in planes){
        val semantic=p.kind=="FLOOR"
        if(!semantic && p.kind!="UNKNOWN")continue
        if(p.normal.y<.95f || minOf(p.width,p.height)<.57f)continue
        val distance=Vector3.dot(head-p.center,p.normal)/p.normal.y
        val offset=abs(distance-height)
        if(distance !in .52f..3.2f || offset>(if(semantic).58f else .19f))continue
        if(p.area<(if(semantic).65f else 1.45f))continue
        val point=head-Vector3.UP*distance
        if(!p.supports(point)){
            // Do not bridge a missing part of the tagged floor with an
            // overlapping unclassified plane, e.g. a low platform.
            if(semantic && p.coversBounds(point))unresolvedEdge=true
            continue
        }
        val score=(if(semantic)20f else 0f)+p.area.coerceAtMost(12f)-offset*2f
        if(score>grade){grade=score;best=RoomHit(p,point,p.normal,distance)}
    }
    return best?.takeUnless{unresolvedEdge && it.plane.kind!="FLOOR"}
}

/**
 * Own one instance for the active Mixed Stage. Call start/stop on the main thread
 * after attaching/before destroying a stationary, unit-scale world Entity.
 * The host Activity owns the permission prompt. Meshes and positions are session-only.
 * RoomReview keeps a local, salted digest of the last confirmed room.
 */
class RoomSense(context: Context, private val world: Entity) {
    companion object {
        const val PERMISSION = "com.picovr.permission.SPATIAL_DATA"
        private const val TAG = "RoomSense"
    }

    private val app = context.applicationContext
    private val check = RoomReview(app)
    private var session: Session? = null
    val hasPermission: Boolean
        get() = app.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    @Volatile var planes: List<RoomPlane> = emptyList()
        private set
    @Volatile var running: Boolean = false
        private set
    internal val snapshotReady get() = running && session?.seeded == true
    internal val reviewProgress get() =
        if (snapshotReady) check.progress else RoomReview.Progress.GATHERING
    internal fun beginReview() = check.begin()
    internal fun review(head:Vector3,height:Float,accepted:Boolean):Boolean =
        check.matches(this,head,height,accepted)

    fun start() {
        if (!hasPermission) {
            stop()
            return
        }
        if (session != null) return
        beginReview()
        val next = Session()
        session = next
        next.begin()
    }

    fun stop() {
        val old = session
        session = null
        running = false
        planes = emptyList()
        check.stop()
        old?.close()
    }

    /** Nearest two-sided hit, with its normal facing the source of the ray. */
    fun hit(origin: Vector3, direction: Vector3, maxDistance: Float = 8f, includePeople: Boolean = false): RoomHit? {
        val ray = direction.unitOrNull() ?: return null
        var best = maxDistance
        var result: RoomHit? = null
        for (p in planes) {
            if (p.kind == "OPENING" || (!includePeople && p.kind == "HUMAN") || p.kind == "VIRTUAL_WALL") continue
            val dot = Vector3.dot(ray, p.normal)
            if (abs(dot) < .0001f) continue
            val distance = Vector3.dot(p.center - origin, p.normal) / dot
            if (distance < .001f || distance > best) continue
            val point = origin + ray * distance
            if (!p.contains(point)) continue
            result = RoomHit(p, point, if (dot < 0f) p.normal else -p.normal, distance)
            best = distance
        }
        return result
    }

    private inner class Session {
        var seeded = false
            private set
        private val failure = CoroutineExceptionHandler { _, error ->
            Log.w(TAG, "Room update interrupted: " + error.javaClass.simpleName)
            if (session === this@Session) stop()
        }
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + failure)
        private val mapped = LinkedHashMap<UUID, RoomPlane>()
        private val pending = LinkedHashMap<UUID, PlaneAnchor?>()
        private var duringLoad: MutableSet<UUID>? = null
        private var batch: Job? = null
        private var subscription: Cancellable? = null
        private var ownsManager = false

        fun begin() {
            scope.launch {
                try {
                    // The Stage can still be attaching when SpatialView.initial returns.
                    while (isActive && world.valid && world.scene == null && hasPermission) delay(120)
                    if (!hasPermission || !world.valid) {
                        stop()
                        return@launch
                    }
                    subscription = PlaneTrackingManager.subscribeAnchorUpdate { update ->
                        scope.launch {
                            if (update.event != AnchorUpdate.Event.UNKNOWN) {
                                val id = update.anchor.anchorUUID
                                duringLoad?.add(id)
                                pending[id] = if (update.event == AnchorUpdate.Event.REMOVED) null
                                              else update.anchor
                                schedule()
                            }
                        }
                    }
                    while (isActive && hasPermission && world.valid && world.scene != null) {
                        val state = PlaneTrackingManager.state
                        if (state == TrackingState.RUNNING) {
                            if (!running) {
                                running = true
                                schedule()
                                seed()
                                seeded = running
                            }
                            delay(850)
                        } else {
                            if (running) clear()
                            if (state == TrackingState.NONE || state == TrackingState.INITIALIZED ||
                                state == TrackingState.STOPPED) {
                                ownsManager = true
                                PlaneTrackingManager.start()
                            }
                            delay(if (PlaneTrackingManager.state == TrackingState.RUNNING) 1L else 1200L)
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Room tracking stopped: " + e.javaClass.simpleName)
                } finally {
                    if (session === this@Session) stop()
                }
            }
        }

        // Subscription comes first. A late snapshot cannot resurrect a removed anchor
        // or roll back a newer pose received while loadAllAnchors was suspended.
        private suspend fun seed() {
            val changed = pending.keys.toMutableSet()
            duringLoad = changed
            try {
                val snapshot = withTimeoutOrNull(3000L) {
                    withContext(Dispatchers.IO) { PlaneTrackingManager.loadAllAnchors() }
                } ?: return
                if (!running || !hasPermission || PlaneTrackingManager.state != TrackingState.RUNNING) return
                for (anchor in snapshot) {
                    if (anchor.anchorUUID !in changed) pending[anchor.anchorUUID] = anchor
                }
                schedule()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Initial room snapshot unavailable: " + e.javaClass.simpleName)
            } finally {
                duringLoad = null
            }
        }

        // Coalesce each UUID independently. Dropping an arbitrary stream event could
        // otherwise lose a removal or the only update for another surface.
        private fun schedule() {
            if (!running || pending.isEmpty() || batch?.isActive == true) return
            batch = scope.launch {
                delay(80)
                if (!hasPermission || !world.valid) {
                    stop()
                    return@launch
                }
                if (PlaneTrackingManager.state != TrackingState.RUNNING) {
                    clear()
                    return@launch
                }
                val changes = pending.toList()
                pending.clear()
                for ((id, anchor) in changes) {
                    val surface = try {
                        anchor?.let { measure(it) }
                    } catch (_: Exception) {
                        null
                    }
                    if (surface == null) mapped.remove(id) else mapped[id] = surface
                }
                planes = mapped.values.toList()
                batch = null
                if (pending.isNotEmpty()) schedule()
            }
        }

        private fun clear() {
            running = false
            seeded = false
            pending.clear()
            mapped.clear()
            planes = emptyList()
        }

        fun close() {
            scope.cancel()
            runCatching { subscription?.cancel() }
            if (ownsManager) runCatching { PlaneTrackingManager.stop() }
        }
    }

    private fun measure(anchor: PlaneAnchor): RoomPlane? {
        val vertices = anchor.vertices
        val indices = anchor.indices.toIntArray()
        if (vertices.size < 3 || indices.size < 3 || indices.size % 3 != 0) return null
        if (indices.any { it !in vertices.indices }) return null

        // Native vertices are anchor-local, while the anchor pose is Stage-relative.
        // Convert once per update, without allocating an Entity or a renderable mesh.
        val pose = world.convertTransformFrom(anchor.transform, null)
        val q = pose.quaternion
        val scale = pose.scale
        val p = Array(vertices.size) { q.rotateVector(vertices[it] * scale) }
        var largest = 0f
        var face = 0
        var axis = Vector3.ZERO
        for (i in indices.indices step 3) {
            val a = p[indices[i]]
            val cross = Vector3.cross(p[indices[i + 1]] - a, p[indices[i + 2]] - a)
            val size = Vector3.dot(cross, cross)
            if (size > largest) {
                largest = size
                face = i
                axis = cross
            }
        }
        var n = axis.unitOrNull() ?: return null
        val stageOrigin = world.convertPositionFrom(Vector3.ZERO, null)
        val up = (world.convertPositionFrom(Vector3.UP, null) - stageOrigin).unitOrNull() ?: return null
        val base = p[indices[face]]
        val facing = when (anchor.planeOrientation) {
            PlaneOrientation.HORIZONTAL_UPWARD -> up
            PlaneOrientation.HORIZONTAL_DOWNWARD -> -up
            else -> stageOrigin - pose.position - base
        }
        if (Vector3.dot(n, facing) < 0f) n = -n
        val right = if (abs(Vector3.dot(n, up)) < .95f) {
            Vector3.cross(up, n)
        } else {
            val ref = if (abs(n.x) < .9f) Vector3.RIGHT else Vector3.UP
            ref - n * Vector3.dot(ref, n)
        }
        val u = right.unitOrNull() ?: return null
        val v = Vector3.cross(n, u)
        val xy = FloatArray(p.size * 2)
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (i in p.indices) {
            val x = Vector3.dot(p[i], u)
            val y = Vector3.dot(p[i], v)
            if (!x.isFinite() || !y.isFinite()) return null
            minX = minOf(minX, x)
            maxX = maxOf(maxX, x)
            minY = minOf(minY, y)
            maxY = maxOf(maxY, y)
            xy[2 * i] = x
            xy[2 * i + 1] = y
        }
        val cx = (minX + maxX) * .5f
        val cy = (minY + maxY) * .5f
        for (i in p.indices) {
            xy[2 * i] -= cx
            xy[2 * i + 1] -= cy
        }
        val origin = pose.position + u * cx + v * cy + n * Vector3.dot(base, n)
        if (!origin.x.isFinite() || !origin.y.isFinite() || !origin.z.isFinite()) return null
        fun plane(center: Vector3) = RoomPlane(
            anchor.anchorUUID, anchor.semantics.name, anchor.planeOrientation.name, center,
            n, u, v, maxX - minX, maxY - minY, origin, xy, indices,
        )
        val result = plane(origin)
        if (result.contains(origin)) return result
        // Concave outlines can have a bounding-box midpoint in empty space.
        return plane(pose.position + (base + p[indices[face + 1]] + p[indices[face + 2]]) / 3f)
    }
}

private fun Vector3.unitOrNull(): Vector3? {
    val len = length()
    return if (len.isFinite() && len > 1e-7f) this / len else null
}


private val furniture=setOf("TABLE","SOFA","CHAIR","CABINET","BED","WASHING_MACHINE","REFRIGERATOR")
private val obstacles=setOf("HUMAN","COLUMN","STAIRWAY")
/** Walls and openings shape the ropes. Furniture and other objects only
 * contribute to the size estimate used for arena art and dodge distances. */
internal fun roomEdges(planes:List<RoomPlane>,ground:RoomPlane?,floor:Float):Pair<List<BoundaryEdge>,List<BoundaryEdge>> {
    val borders=mutableListOf<BoundaryEdge>()
    val blockers=mutableListOf<BoundaryEdge>()
    for(p in planes){
        if(p.kind=="FLOOR" || p.kind=="CEILING" || p.vertices.isEmpty())continue
        if(p.kind=="UNKNOWN" && p.id==ground?.id)continue
        val low=p.vertices.minOf{it.y}-floor
        val top=p.vertices.maxOf{it.y}-floor
        if(top<.095f || low>2.28f)continue
        val upright=kotlin.math.abs(p.normal.y)<.32f
        val wall=p.kind=="WALL"
        val aperture=p.kind=="OPENING" || p.kind=="DOOR" || p.kind=="VIRTUAL_WALL"
        val fixed=p.kind in furniture
        val safety=fixed || p.kind in obstacles
        val kind=if(fixed)LineType.OBJECT else LineType.UNCERTAIN
        if(!safety && top<.38f)continue
        if(upright){
            val tangent=Footprint(p.normal.z,-p.normal.x).unit()
            val pts=p.vertices.map{Footprint(it.x,it.z)}
            val a=pts.minBy{it.dot(tangent)}
            val b=pts.maxBy{it.dot(tangent)}
            val width=(b-a).length()
            val rise=top-low
            if(width<.055f)continue
            if((wall||aperture) && width>=.32f && rise>=.72f && top>=.8f && p.area>=.24f){
                borders+=BoundaryEdge(a,b,if(wall)LineType.WALL else LineType.OPENING)
            }else if(safety || (!aperture && p.kind!="WALL_ART" && p.kind!="WINDOW" &&
                         rise>=.28f && width>=.18f && p.area>=.08f)){
                blockers+=BoundaryEdge(a,b,kind,top)
            }
        }else if(!aperture && p.normal.y>.80f && top<2.04f && (safety || p.area>=.075f)){
            val points=p.vertices.map{Footprint(it.x,it.z)}.distinct().sortedWith(compareBy({it.x},{it.z}))
            if(points.size<3)continue
            fun hull(list:List<Footprint>):List<Footprint>{
                val h=ArrayList<Footprint>()
                for(t in list){
                    while(h.size>1 && (h.last()-h[h.lastIndex-1]).cross(t-h.last())<=.00001f)h.removeAt(h.lastIndex)
                    h+=t
                }
                return h.dropLast(1)
            }
            val perimeter=hull(points)+hull(points.asReversed())
            if(perimeter.size<3)continue
            val edges=perimeter.mapIndexed{i,a->BoundaryEdge(a,perimeter[(i+1)%perimeter.size],kind,top)}
                .filter{it.length>.005f}
            val area=kotlin.math.abs(edges.sumOf{it.a.cross(it.b).toDouble()})*.5
            if(area>(if(safety).012 else .075))blockers+=edges
        }
    }
    return borders to blockers
}

internal fun roomBoundary(planes:List<RoomPlane>,at:Footprint,ground:RoomPlane?,floor:Float):ArenaBoundary {
    val (borders,blockers)=roomEdges(planes,ground,floor)
    return boundaryFromEdges(at,ground,borders,blockers)
}

internal fun boundaryFromEdges(at:Footprint,ground:RoomPlane?,borders:List<BoundaryEdge>,blockers:List<BoundaryEdge>):ArenaBoundary {
    val footprint=ground?.outline?.takeIf{it.isNotEmpty()}?.let{segments->
        FloatArray(ArenaBoundary.angles.size){i->
            val dir=ArenaBoundary.angles[i]
            val range=segments.minOf{it.ray(at,dir)}
            if(range.isFinite())range else 1.15f
        }
    }
    return ArenaBoundary.create(at,borders,blockers,footprint)
}
