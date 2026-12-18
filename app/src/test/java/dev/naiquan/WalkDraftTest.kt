package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

class WalkDraftTest {
    private val here=Footprint(0f,0f)
    private val north=Footprint(0f,-1f)
    private val corners=listOf(Footprint(-2f,-1.5f),Footprint(2f,-1.5f),Footprint(2f,1.5f),Footprint(-2f,1.5f))
    private val box=corners.mapIndexed{i,p->BoundaryEdge(p,corners[(i+1)%4],LineType.WALL)}
    private fun SurveyProjection.u(point:Footprint)=x(point)/SurveyProjection.WIDTH
    private fun SurveyProjection.v(point:Footprint)=y(point)/SurveyProjection.HEIGHT
    private fun WalkDraft.grab(p:Footprint)=begin(map.u(p),map.v(p))
    private fun WalkDraft.toPoint(p:Footprint)=drag(map.u(p),map.v(p))

    @Test fun rotatedMapAndWorldCoordinatesAreInverse(){
        val map=SurveyProjection.fit(box,here,Footprint(-.6f,.8f))
        for(p in corners+here){
            assertTrue((map.point(map.u(p),map.v(p))-p).length()<.00001f)
        }
    }
    @Test fun directFinishNeverRequiresWallsOrWalking(){
        val draft=WalkDraft{}
        val fallback=ArenaBoundary.create(here,emptyList(),emptyList(),null)
        draft.update(here,north,fallback.borders,0f,true)
        assertFalse(draft.active)
        assertTrue(RingEdit.contains(draft.edges,here))
        assertFalse(draft.begin(.5f,.5f))
        assertFalse(draft.canUndo)
    }
    @Test fun slowPreviewNeverReplacesANewerEditOrConfirmation(){
        val queue=mutableListOf<Runnable>()
        val draft=WalkDraft(java.util.concurrent.Executor{queue.add(it)}){}
        draft.observeWalls(box)
        draft.update(here,north,box,0f)
        draft.observeWalls(box)
        draft.update(here,north,box,1f)
        assertEquals(1,queue.size)
        assertTrue(draft.grab(box[1].center))
        draft.toPoint(Footprint(1.4f,0f))
        draft.end()
        queue.removeAt(0).run()
        draft.update(here,north,box,1.4f)
        assertEquals(1.4f,draft.edges[1].center.x,.001f)
        draft.undo()
        draft.update(here,north,box,2f)
        assertEquals(1,queue.size)
        val beyond=Footprint(0f,3f)
        draft.update(beyond,north,box,2.02f,true)
        val accepted=draft.edges
        queue.removeAt(0).run()
        draft.update(beyond,north,box,2.3f)
        assertEquals(accepted,draft.edges)
        assertTrue(RingEdit.contains(accepted,beyond))
    }
    @Test fun oldWallsSurviveLossAndDeliberateEditWinsUntilUndo(){
        var preview=listOf<BoundaryEdge>()
        val draft=WalkDraft{preview=it}
        draft.observeWalls(box)
        draft.update(here,north,box,0f)
        assertEquals(box,preview)
        assertTrue(draft.grab(box[1].center))
        assertFalse(draft.corner)
        assertFalse(draft.begin(.1f,.3f))
        val locked=draft.map
        draft.toPoint(Footprint(1.4f,0f))
        assertSame(locked,draft.map)
        assertEquals(1.4f,preview[1].center.x,.001f)
        draft.end()
        assertTrue(draft.canUndo)
        assertTrue(draft.lockedShape)
        draft.observeWalls(emptyList())
        draft.update(here,north,box,2f,true)
        assertEquals(1.4f,draft.edges[1].center.x,.001f)
        assertEquals(box,draft.walls)
        draft.undo()
        assertEquals(box,preview)
        assertFalse(draft.adjusted)
        assertFalse(draft.canUndo)
        assertTrue(draft.active)
    }
    @Test fun invalidDragKeepsLastGoodPreviewAndLostReleaseResets(){
        val draft=WalkDraft{}
        draft.observeWalls(box)
        draft.update(here,north,box,0f)
        assertTrue(draft.grab(corners[0]))
        assertTrue(draft.corner)
        draft.toPoint(Footprint(-1.4f,-1.2f))
        val good=draft.edges
        assertNotEquals(box,good)
        draft.toPoint(Footprint(2f,1.5f))
        assertEquals(good,draft.edges)
        draft.reset()
        assertFalse(draft.busy)
        assertFalse(draft.active)
        assertTrue(draft.trail.isEmpty() && draft.walls.isEmpty() && draft.edges.isEmpty())
    }
    @Test fun automaticallyCollectedPathIsKeptWhenReturningToStart(){
        val draft=WalkDraft{}
        val base=ArenaBoundary.create(here,emptyList(),emptyList(),null).borders
        for(i in 0..60){
            val at=Footprint(if(i<=30)i*.15f else (60-i)*.15f,0f)
            draft.update(at,north,base,.1f*i,i==60)
        }
        assertTrue(draft.active && draft.lockedShape)
        assertTrue(RingEdit.contains(draft.edges,Footprint(4.5f,0f)))
        assertTrue(RingEdit.contains(draft.edges,here))
    }
    @Test fun boundedUndoStillReturnsToAutomaticAfterManyEdits(){
        val draft=WalkDraft{}
        draft.observeWalls(box)
        draft.update(here,north,box,0f)
        repeat(30){i->
            assertTrue(draft.grab(draft.edges[1].center))
            draft.toPoint(Footprint(if(i%2==0)1.5f else 1.1f,0f))
            draft.end()
        }
        repeat(24){draft.undo()}
        assertEquals(box,draft.edges)
        assertFalse(draft.adjusted)
        assertFalse(draft.canUndo)
    }
}
