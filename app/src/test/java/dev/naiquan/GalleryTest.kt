package dev.naiquan

import dev.naiquan.ui.GalleryEvent
import dev.naiquan.ui.GalleryViewModel
import dev.naiquan.domain.model.InspectionAngle
import org.junit.Assert.*
import org.junit.Test

class GalleryTest {
    @Test fun sourceModelUsesTheSameAngleAndNeverEntersCombat(){
        val vm=GalleryViewModel()
        vm.send(GalleryEvent.ChangeAngle)
        vm.send(GalleryEvent.Compare)
        assertTrue(vm.state.value.source)
        assertEquals(InspectionAngle.THREE_QUARTER,vm.state.value.angle)
        vm.send(GalleryEvent.ChangeForm(1))
        assertFalse(vm.state.value.source)
        assertEquals(2,vm.state.value.form)
    }
    @Test fun everyPreviewHasAPracticeMatch() {
        val vm=GalleryViewModel()
        val seen=mutableSetOf<Int>()
        vm.send(GalleryEvent.ToggleSpeed)
        vm.send(GalleryEvent.ChangeAngle)
        repeat(12){
            val state=vm.state.value
            assertTrue(state.slow)
            assertEquals(InspectionAngle.THREE_QUARTER,state.angle)
            assertTrue(Campaign.levels.any{it.id in 1..21&&it.form==state.form})
            seen.add(state.form)
            vm.send(GalleryEvent.ChangeForm(-1))
        }
        assertEquals((1..12).toSet(),seen)
        assertEquals(1,vm.state.value.form)
        vm.send(GalleryEvent.ChangeAngle)
        assertEquals(InspectionAngle.PROFILE,vm.state.value.angle)
        vm.send(GalleryEvent.ChangeAngle)
        assertEquals(InspectionAngle.FRONT,vm.state.value.angle)
    }
    @Test fun changeOfOpponentCancelsOldRipples(){
        val model=SoftTissue()
        model.contact("HEAD",1f,1)
        model.tick(0f)
        model.contact("BELLY",1f,-1)
        model.clear()
        model.tick(.1f)
        assertTrue(model.weights.all{it==0f})
        assertEquals(0f,model.tilt,0f)
        model.contact("LEFT",.8f,-1)
        model.tick(.14f)
        assertTrue(model.weights[1]>.1f)
    }
}
