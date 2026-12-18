package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

class FinaleReachTest {
    private val belly=FrogProfiles.socket(1,Part.BELLY)
    private val bounds=FrogProfiles.envelope(1)
    private val pose=FinaleReach()

    @Test fun invitationPlacesTheActualSkinAndRingAtEyeLevelForStandingOrSeatedPlayers(){
        for(eyes in listOf(.90f,1.15f,1.55f,1.96f))for(arm in listOf(.35f,.58f,.85f)){
            pose.update(true,8f,arm,(eyes/1.55f).coerceIn(.68f,1.25f))
            val base=eyes+pose.chestY-FinaleReach.CHEST*pose.scale
            assertEquals(eyes,base+belly[1]*pose.scale,.0001f)
            val skin=pose.depth-belly[2]*pose.scale
            assertEquals(pose.contact,skin-FinaleReach.RIM,.0001f)
            assertTrue(pose.contact in .36f.. .56f)
            // Hand tracking and the 11.5 cm virtual fingertip use the same mark.
            assertTrue(pose.contact<=arm+.015f)
            assertTrue(pose.contact-.115f in .24f..arm)
        }
    }

    @Test fun theInvitationSettlesBeforeItCanBeTouchedAndOnlyDescendsOnceAccepted(){
        val scene=Invitation()
        scene.tick(7.9f,false)
        pose.update(true,scene.time,.58f,1f)
        val height=pose.chestY
        val depth=pose.depth
        repeat(90){
            scene.tick(.1f,false)
            pose.update(true,scene.time,.58f,1f)
            assertEquals(height,pose.chestY,0f)
            assertEquals(depth,pose.depth,0f)
        }
        scene.tick(.02f,true)
        scene.tick(3f,false)
        pose.update(true,scene.time,.58f,1f)
        assertEquals(-.40f,pose.chestY,.0001f)
        assertEquals(1f,pose.scale,0f)
    }

    @Test fun farewellLeavesTheFingerInFrontOfTheBodyAtTheSameReach(){
        for(arm in listOf(.35f,.58f,.85f)){
            pose.update(true,8f,arm,1f)
            val contact=pose.contact
            for(time in listOf(2.7f,3f,12f,60f)){
                pose.update(false,time,arm,1f)
                assertEquals(contact,pose.contact,0f)
                assertEquals(0f,pose.chestY,.0001f)
                assertTrue(pose.depth-bounds[1]*pose.scale>contact+.14f)
            }
        }
    }

    @Test fun promptClearsTheHeadThroughoutBothApproaches(){
        for(wake in listOf(true,false))for(arm in listOf(.35f,.58f,.85f))
            for(normal in listOf(.68f,1f,1.25f))for(step in 0..110){
                pose.update(wake,step*.1f,arm,normal)
                val front=pose.depth-bounds[1]*pose.scale
                val crown=pose.chestY+(bounds[2]-FinaleReach.CHEST)*pose.scale
                assertTrue(front>.35f)
                assertTrue(pose.ribbonSlope>crown/front+.10f)
                assertTrue(pose.ribbonSlope<.80f)
            }
    }
}
