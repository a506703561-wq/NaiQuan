package dev.naiquan

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class RingEditTest {
    private val centre = Footprint(0f, 0f)
    private fun loop(vararg points: Footprint) = points.mapIndexed { i, p ->
        BoundaryEdge(p, points[(i + 1) % points.size], LineType.GAP)
    }
    private val square = loop(
        Footprint(-1f, -1f), Footprint(1f, -1f), Footprint(1f, 1f), Footprint(-1f, 1f)
    )
    private fun wall(z: Float, from: Float = -2f, to: Float = 2f) =
        BoundaryEdge(Footprint(from, z), Footprint(to, z), LineType.WALL, 2.8f)
    private fun closed(out: List<BoundaryEdge>) {
        for (i in out.indices) assertEquals(out[i].b, out[(i + 1) % out.size].a)
    }

    @Test fun edgeDragChangesWidthOrHeightWithoutShearingOrAccumulating() {
        fun move(index: Int, x: Float, z: Float) = requireNotNull(
            RingEdit.move(square, index, false, Footprint(x, z), centre, emptyList())
        )
        val first = move(0, 4f, -.2f)
        val second = move(0, -.5f, -.45f)
        assertEquals(-1.2f, first[0].a.z, .0001f)
        assertEquals(-1.45f, second[0].a.z, .0001f)
        assertEquals(-1f, second[0].a.x, .0001f)
        assertEquals(1f, second[0].b.x, .0001f)
        assertSame(square[2], second[2])
        assertEquals(2.45f, second[1].length, .0001f)
        closed(second)
        val wider = move(3, -.4f, .7f)
        assertEquals(-1.4f, wider[0].a.x, .0001f)
        assertEquals(2.4f, wider[2].length, .0001f)
        closed(wider)
        assertEquals(square, move(0, .6f, 0f))
        assertEquals(square, move(0, 0f, 0f))
    }

    @Test fun slopesExtendAlongNeighboursAndSplitStraightRunsStayFinite() {
        val trapezoid = loop(Footprint(-1f,-1f), Footprint(1f,-1f), Footprint(2f,1f), Footprint(-2f,1f))
        val inset = requireNotNull(RingEdit.move(trapezoid, 0, false, Footprint(0f,.4f), centre, emptyList()))
        assertEquals(-1.2f, inset[0].a.x, .0001f)
        assertEquals(1.2f, inset[0].b.x, .0001f)
        for (i in listOf(1,3)) assertEquals(0f, inset[i].tangent.cross(trapezoid[i].tangent), .0001f)
        val split = loop(
            Footprint(-2f,-1f), Footprint(-1f,-1f), Footprint(1f,-1f),
            Footprint(2f,-1f), Footprint(2f,1f), Footprint(-2f,1f)
        )
        val part = requireNotNull(RingEdit.move(split, 1, false, Footprint(.9f,-.3f), centre, emptyList()))
        assertEquals(Footprint(-1f,-1.3f), part[1].a)
        assertEquals(Footprint(1f,-1.3f), part[1].b)
        closed(part)
    }

    @Test fun cornerEditsBothIncidentEdgesIncludingTheWrapAndPreservesOtherMetadata() {
        val source = square.mapIndexed { i, edge ->
            edge.copy(type = if (i == 1) LineType.OPENING else LineType.WALL, height = i + 1f)
        }
        val out = requireNotNull(RingEdit.move(source, 0, true, Footprint(-.2f,.15f), centre, emptyList()))
        assertEquals(Footprint(-1.2f,-.85f), out.first().a)
        assertEquals(LineType.GAP, out[0].type)
        assertEquals(LineType.GAP, out[3].type)
        assertSame(source[1], out[1])
        assertSame(source[2], out[2])
        assertEquals(Footprint(-1f,-1f), source[0].a)
        closed(out)
    }

    @Test fun snapsToNearestFiniteWallInEitherDirectionAndReleasesAfterDrag() {
        val real = wall(-1.46f, 2f, -2f)
        val choices = listOf(wall(-1.52f), real)
        for (walls in listOf(choices, choices.reversed())) {
            val out = requireNotNull(RingEdit.move(square, 0, false, Footprint(.5f,-.45f), centre, walls))
            assertEquals(-1.46f, out[0].a.z, .0001f)
            assertEquals(-1.46f, out[0].b.z, .0001f)
            assertEquals(LineType.WALL, out[0].type)
            assertEquals(real.height, out[0].height, 0f)
            closed(out)
            val free = requireNotNull(RingEdit.move(out, 0, false, Footprint(0f,.26f), centre, walls))
            assertEquals(LineType.GAP, free[0].type)
            assertEquals(-1.2f, free[0].a.z, .0001f)
        }
    }

    @Test fun movingACornerOntoAWallMarksOnlyTheAlignedSegment() {
        val out = requireNotNull(RingEdit.move(square, 0, true, Footprint(-.42f,.05f), centre, listOf(wall(-1f))))
        assertEquals(-1.42f, out[0].a.x, .0001f)
        assertEquals(-1f, out[0].a.z, .0001f)
        assertEquals(LineType.WALL, out.first().type)
        assertEquals(LineType.GAP, out.last().type)
        closed(out)
    }

    @Test fun noPhantomWallsAcrossShortMeasurementsFurnitureOrDoors() {
        val surface = wall(-1.4f)
        val short = wall(-1.4f,-.25f,.25f)
        for (walls in listOf(
            listOf(short), listOf(surface.copy(type = LineType.OBJECT)),
            listOf(surface.copy(type = LineType.FLOOR)), listOf(surface.copy(type = LineType.OPENING)),
            listOf(surface, short.copy(type = LineType.OPENING))
        )) {
            val out = requireNotNull(RingEdit.move(square, 0, false, Footprint(0f,-.35f), centre, walls))
            assertEquals(-1.35f, out[0].a.z, .0001f)
            assertEquals(LineType.GAP, out[0].type)
        }
    }

    @Test fun retainsOnlyThePlayersPositionAndFallsBackIfASnapWouldExcludeIt() {
        val head = Footprint(.2f, -.63f)
        val out = requireNotNull(RingEdit.move(square, 0, false, Footprint(0f,.33f), head, listOf(wall(-.6f))))
        assertEquals(-.67f, out[0].a.z, .0001f)
        assertTrue(RingEdit.contains(out, head))
        assertFalse(RingEdit.contains(out, Footprint(.2f,-.8f)))
        assertNull(RingEdit.move(square, 0, false, Footprint(0f,.6f), head, emptyList()))
        assertNull(RingEdit.move(square, 0, false, Footprint(0f,1f), centre, emptyList()))
    }

    @Test fun concaveInteriorUsesTheActualPolygonAndBothWindings() {
        val points = arrayOf(
            Footprint(0f,0f), Footprint(3f,0f), Footprint(3f,1f),
            Footprint(1f,1f), Footprint(1f,3f), Footprint(0f,3f)
        )
        for (shape in listOf(loop(*points), loop(*points.reversedArray()))) {
            assertTrue(RingEdit.contains(shape, Footprint(.5f,1f)))
            assertTrue(RingEdit.contains(shape, Footprint(2f,.5f)))
            assertFalse(RingEdit.contains(shape, Footprint(2f,2f)))
            assertFalse(RingEdit.contains(shape, Footprint(1f,1f)))
            assertFalse(RingEdit.contains(shape, Footprint(1f,2f)))
        }
        val shape = loop(*points)
        // The player remains inside the left leg but the new diagonal crosses the notch.
        assertNull(RingEdit.move(shape, 2, true, Footprint(-2.5f,1f), Footprint(.25f,.25f), emptyList()))
    }

    @Test fun rejectsCollapsedEdgesOpenLoopsNonFiniteInputAndInvalidHandles() {
        fun corner(dx: Float, dz: Float) = RingEdit.move(square, 0, true, Footprint(dx,dz), centre, emptyList())
        assertNull(corner(2f,0f))
        assertNull(corner(1.98f,0f))
        assertNull(corner(0f,Float.NaN))
        assertNull(corner(Float.POSITIVE_INFINITY,0f))
        assertNull(RingEdit.move(square, -1, false, centre, centre, emptyList()))
        assertNull(RingEdit.move(square, square.size, false, centre, centre, emptyList()))
        assertNull(RingEdit.move(square.dropLast(1), 0, false, centre, centre, emptyList()))
        assertFalse(RingEdit.contains(emptyList(), centre))
        assertFalse(RingEdit.contains(square, Footprint(Float.NaN,0f)))
    }

    @Test fun tinyScanSeamsCloseAndAnUnmeasuredRoomCanStillBeEdited() {
        val measured = square.toMutableList()
        measured[1] = measured[1].copy(b = Footprint(1f,.985f))
        val joined = requireNotNull(RingEdit.move(measured, 0, false, Footprint(0f,.2f), centre, emptyList()))
        closed(joined)
        val virtual = ArenaBoundary.create(centre, emptyList(), emptyList(), null).borders
        val offset = virtual.first().tangent.turn() * .25f
        val revised = requireNotNull(RingEdit.move(virtual, 0, false, offset, centre, emptyList()))
        closed(revised)
        assertTrue(RingEdit.contains(revised, centre))
        assertTrue(abs(revised.first().length - virtual.first().length) < .2f)
    }
}
