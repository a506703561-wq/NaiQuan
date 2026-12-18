package dev.naiquan

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3 as V
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class SurgeArtTest {
    private val eye=V(0f,1.60f,0f)
    private val chest=V(0f,1.35f,-1.10f)
    private val turn=Quat(0f,0f,0f,1f)

    @Test fun fullSequencesUseBoundedInstancesAndSingleClock(){
        val export=System.getenv("NAIQUAN_SURGE_PREVIEW")?.let{StringBuilder()}
        val all=mutableSetOf<String>()
        for(kind in TrailBoss.entries){
            val s=BossSurge(kind)
            val loaded=SurgeArt.assets(kind)
            val frames=when(kind){
                TrailBoss.RIFT->floatArrayOf(8.93f,11.33f,22.75f)
                TrailBoss.ORBIT->floatArrayOf(3.41f,11.31f,14.46f)
                TrailBoss.ECHO->floatArrayOf(2.02f,2.74f,5.87f)
            }
            var shot=0
            var capture=false
            val instances=mutableSetOf<Pair<String,String>>()
            val pool=mutableSetOf<Pair<String,String>>()
            var count=0
            val art=SurgeArt({name,key,p,q,d->
                assertTrue(instances.add(name to key))
                assertTrue(name in loaded)
                pool.add(name to key)
                all.add(name)
                // A receding sky hemisphere can pivot behind the player.
                // Its origin is not a visible surface (vertices at 5–8 m).
                val shell=name.startsWith("surge_night_") || name.startsWith("surge_sever_")
                assertTrue(p.x.isFinite() && p.y.isFinite() && p.z.isFinite())
                assertTrue(name,shell || p.z<=-.35f || name.startsWith("surge_altar_") && (p-eye).length()>2f)
                assertEquals(1f,q.x*q.x+q.y*q.y+q.z*q.z+q.w*q.w,.001f)
                val bound=when(name){
                    "surge_streaks","surge_cleave","surge_fault","surge_rubble","surge_gates"->4.15f
                    "surge_cut","surge_beam","surge_counter"->3.11f
                    else->2f
                }
                assertTrue(d.x>0f && d.y>0f && d.z>0f && maxOf(d.x,d.y,d.z)<bound)
                if(capture)export?.appendLine(listOf(kind.name,shot,name,p.x,p.y,p.z,q.x,q.y,q.z,q.w,
                    d.x,d.y,d.z).joinToString("\t"))
            },{_,_,_,_->count++})
            while(!s.done){
                val punch=kind==TrailBoss.ECHO && s.releaseAge>=.19f+EchoTiming.DRIVE*s.successes
                s.step(1f/90f,if(punch)Controls(listOf(Strike(Punch.JAB,Part.CHEST,s.successes%2==0)))
                    else if(kind==TrailBoss.ORBIT)Controls(leftGuard=s.guardSide<=0,rightGuard=s.guardSide>=0)
                    else Controls(leanSide=s.side,lean=s.side!=0,duck=s.side==0))
                capture=shot<3 && s.age>=frames[shot]
                val dx=if(kind==TrailBoss.ORBIT).045f+.16f*((.72f-s.charge)/.23f).coerceIn(0f,1f) else .19f
                fun draw(){
                    instances.clear()
                    art.draw(s,eye,chest,turn,1f,V(-dx,1.36f,-.815f),V(dx,1.36f,-.815f),V(.36f,1.41f,-.77f))
                }
                draw()
                if(capture){assertTrue(instances.size>=3);shot++;capture=false}
                val samples=count
                draw()
                assertEquals(samples,count)
                if(s.done)assertTrue(instances.isEmpty())
            }
            assertEquals(3,shot)
            assertTrue(s.passed)
            // Budget over the full cast, including one burst per confirmed
            // contact, without growing the live instance pool.
            val budget=when(kind){TrailBoss.RIFT->52;TrailBoss.ORBIT->48;TrailBoss.ECHO->36+EchoTiming.TARGET}
            assertTrue("particles $kind $count",count in 6..budget)
            // RIFT previously created the six half-meshes only on failure.
            assertTrue("pool $kind $pool",pool.size<=when(kind){TrailBoss.ORBIT->24;TrailBoss.ECHO->26;else->32})
            val exclusive=when(kind){
                TrailBoss.RIFT->emptySet()
                TrailBoss.ORBIT->setOf("surge_implosion","surge_orbit_embers")
                TrailBoss.ECHO->setOf("surge_overload","surge_echo_embers")
            }
            assertEquals(loaded.toSet()-exclusive,pool.map{it.first}.toSet())
            assertTrue(exclusive.none{it in all})
            for(stage in listOf(false,true)){
                val lost=BossSurge(kind)
                var peak=0
                while(!lost.done){
                    lost.step(1f/90f,Controls())
                    instances.clear()
                    art.draw(lost,eye,chest,turn,1f,null,null,null,stage=stage)
                    val names=instances.map{it.first}.toSet()
                    val cut=kind==TrailBoss.RIFT
                    val hit=if(cut)RiftTiming.STRIKE+.085f else SurgeFinish.BURST
                    if(lost.finaleAge<hit || lost.done)assertTrue(exclusive.none{it in names})
                    if(lost.finaleAge-hit in .12f.. .36f)assertTrue(names.containsAll(
                        exclusive.filter{stage || !it.startsWith("surge_night")}))
                    if(cut && lost.finaleAge-hit in .17f.. .72f){
                        assertFalse(names.any{it in listOf("surge_night","surge_altar","surge_ink","surge_fault",
                            "surge_seal","surge_rubble","surge_cut","surge_cleave")})
                        assertEquals(stage,"surge_night_l" in names)
                        assertEquals(stage,"surge_night_r" in names)
                        assertTrue("surge_altar_l" in names && "surge_altar_r" in names)
                        assertTrue("surge_sever_l" in names && "surge_sever_r" in names)
                    }
                    if(cut && lost.finaleAge-hit>.80f)assertTrue(names.isEmpty())
                    if(!cut && lost.finaleAge>=hit){
                        assertTrue(names.none{it=="surge_purple" || it=="surge_beam" || it=="surge_counter"})
                        if(lost.finaleAge in 1.3f..1.5f){
                            assertEquals(1f,SurgeFinish.portrait(lost),.001f)
                            assertTrue("surge_implosion" !in names && "surge_overload" !in names)
                            if(lost.finaleAge>1.39f)assertTrue(exclusive.none{it in names})
                        }
                    }
                    peak=maxOf(peak,instances.size)
                }
                assertTrue(peak<=26 && instances.isEmpty())
                assertEquals(0f,SurgeFinish.portrait(lost),.001f)
            }
            assertEquals(loaded.toSet(),pool.map{it.first}.toSet())
        }
        // The two eye meshes now live on the orbit rig, outside the FX pool.
        assertEquals(53,all.size)
        if(export!=null)File(requireNotNull(System.getenv("NAIQUAN_SURGE_PREVIEW"))).writeText(export.toString())
    }

    @Test fun violetCannonConvergesLaunchesAndYieldsGroundPerContact(){
        val s=BossSurge(TrailBoss.ECHO)
        val frog=FrogActing()
        val partner=CompanionCast()
        val export=System.getenv("NAIQUAN_ECHO_PREVIEW")
        val motion=System.getenv("NAIQUAN_ECHO_MOTION")
        val sequence=StringBuilder()
        var frame=0
        val rows=StringBuilder()
        val marks=floatArrayOf(.92f,2.02f,2.49f,2.74f,4.39f,12.72f)
        var shot=0
        var capture=false
        var core=0f
        var nozzle=0f
        var counter=0f
        var launchCount=0
        var widest=0f
        var pinch=0f
        var previous=1f
        var returns=0
        val art=SurgeArt({name,key,p,q,d->
            assertNotEquals("surge_blue",name)
            if(name=="surge_seed" && key=="wave3")core=d.x
            if(name=="surge_beam" && key=="wave3")nozzle=d.x
            if(name=="surge_counter" && key=="wave4")counter=d.z
            if(name=="surge_seed" && key=="wave4" && s.successes>0 && !s.settling){
                assertTrue("An idle second must not erase a punch",p.z<=previous+.0001f)
                previous=p.z
            }
            if(capture && export!=null)rows.appendLine(listOf("ECHO",shot,name,p.x,p.y,p.z,
                q.x,q.y,q.z,q.w,d.x,d.y,d.z).joinToString("\t"))
            if(motion!=null && frame%3==0)sequence.appendLine(listOf("ECHO",frame,name,p.x,p.y,p.z,
                q.x,q.y,q.z,q.w,d.x,d.y,d.z).joinToString("\t"))
        },{_,_,b,tint->
            assertNotEquals(ImpactParticles.Tint.GOLD,tint)
            if(b==ImpactParticles.Burst.LAUNCH)launchCount++
            if(tint==ImpactParticles.Tint.AQUA)returns++
        })
        while(!s.done){
            val punch=s.releaseAge>=.19f+EchoTiming.DRIVE*s.successes
            s.step(1f/90f,if(punch)Controls(listOf(Strike(Punch.JAB,Part.CHEST,s.successes%2==0))) else Controls())
            capture=shot<marks.size && s.age>=marks[shot]
            frog.cast.sample(frog,s)
            partner.sample(s)
            // The wrist trajectories come from the in-game pose sampler.
            // Stand-in hand sockets avoid a dependency on the native rig.
            val root=chest+V(frog.x,-1.04f,frog.z+.065f)
            val shoulder=chest+partner.shoulder(1,1f,1.1f)
            val assist=shoulder+partner.wrist(-1f,true)*.767f+V(-.095f,.09f,.04f)
            core=0f;nozzle=0f;counter=0f
            art.draw(s,eye,chest,turn,1f,root+frog.cast.left.wrist,root+frog.cast.right.wrist,assist)
            frame++
            if(s.releaseAge<0f){
                assertEquals(0f,nozzle,0f)
                widest=maxOf(widest,core)
            }
            if(capture){
                when(shot){
                    2->{pinch=core;assertTrue(core>0f && core<.65f*widest)}
                    3->assertTrue(nozzle>.085f && core>2f*pinch && counter==0f)
                    4->assertTrue(counter>0f && nozzle>0f)
                    5->assertTrue(s.passed && nozzle==0f && counter>.15f)
                }
                shot++
            }
        }
        assertEquals(6,shot)
        assertEquals(1,launchCount)
        assertEquals(s.beats,returns)
        if(export!=null)File(export).writeText(rows.toString())
        if(motion!=null)File(motion).writeText(sequence.toString())
    }

    @Test fun secondAccentAlwaysCollidesButOnlyRealPunchesAdvance(){
        val s=BossSurge(TrailBoss.ECHO)
        var collision=false
        var shards=false
        var returns=0
        var position=V.ZERO
        var splits=0
        val art=SurgeArt({name,key,p,_,d->
            if(name=="surge_clash")collision=d.x>.15f
            if(name=="surge_shards")shards=d.x>.18f
            if(name=="surge_counter")returns++
            if(name=="surge_seed" && key=="wave4")position=p
        },{_,_,b,tint->
            if(b==ImpactParticles.Burst.SHATTER && tint==ImpactParticles.Tint.PEARL)splits++
        })
        fun draw(){art.draw(s,eye,chest,turn,1f,null,null,null)}
        s.step(s.windup+.35f,Controls())
        draw()
        val at=position
        s.step(.260f,Controls())
        draw();draw()
        assertTrue(collision && shards)
        assertEquals(1,splits)
        assertEquals(3,returns)
        assertEquals(.25f,s.playerShare,0f)
        assertEquals(0,s.successes)
        assertEquals(at,position)
    }

    @Test fun sidestepDoesNotMoveIncomingCutWithViewer(){
        val s=BossSurge(TrailBoss.RIFT)
        // Before the curved edge sweeps back across the centre line.
        s.step(RiftTiming.FIRST_CUT+.15f,Controls())
        var slice=V.ZERO
        val art=SurgeArt({name,key,p,_,_->if(name=="surge_streaks" && key=="wave0")slice=p},{_,_,_,_->})
        art.draw(s,eye,chest,turn,1f,null,null,null)
        val first=slice
        assertTrue(abs(first.x)>.08f)
        art.draw(s,eye+V(-.18f,0f,0f),chest,Quat(0f,.1f,0f,.995f),1f,null,null,null)
        assertEquals(first,slice)
    }

    @Test fun platformSupportsFeetAndBladesHaveNoGameplayAuthority(){
        val s=BossSurge(TrailBoss.RIFT)
        var roof=V.ZERO
        var first=Float.POSITIVE_INFINITY
        var starts=0
        var huge=false
        val previous=mutableSetOf<String>()
        val current=mutableSetOf<String>()
        val art=SurgeArt({name,key,p,_,d->
            if(name=="surge_altar" || name=="surge_pale")roof=p
            if(name=="surge_streaks"){
                first=minOf(first,s.age)
                if(key !in previous && key in setOf("wave0","wave1","wave2","wave3"))starts++
                current.add(key)
                huge=huge || d.x>2.75f
            }
        },{_,_,_,_->})
        while(!s.done){
            s.step(1f/90f,Controls())
            val body=art.shrine(s,eye,chest,turn,1f)
            current.clear()
            art.draw(s,eye,chest,turn,1f,null,null,null)
            if(s.age>=RiftTiming.RISE+.1f && s.outro<.01f && body.opening==0f)assertEquals(body.feet,roof)
            if(body.opening>.95f && s.outro==0f)assertTrue(body.feet.x< -1f && body.feet.y>body.roof.y)
            if(s.age>=RiftTiming.ALTAR_READY && s.outro<.01f){
                assertEquals(1.79f,roof.y,.001f)
                assertEquals(-2.92f,roof.z,.001f)
            }
            if(s.age<s.windup)assertEquals(0,s.resolved)
            previous.clear()
            previous.addAll(current)
        }
        assertTrue(first>RiftTiming.SEAL_READY && first<s.windup)
        assertTrue(huge && starts>110)
        assertEquals(10,s.resolved)
        assertEquals(0,s.successes)
        assertEquals(.31f,art.shrine(s,eye,chest,turn,1f).feet.y,.001f)
    }

    @Test fun oneLastCleaveAfterTheTenDodgesTravelsForwardWithoutAdditionalDamage(){
        for(stage in listOf(true,false)){
            val s=BossSurge(TrailBoss.RIFT)
            val visible=mutableSetOf<String>()
            var launches=0
            var position=V.ZERO
            val art=SurgeArt({name,_,p,_,scale->
                visible.add(name)
                if(name=="surge_cleave"){
                    assertTrue(scale.y>2f && p.z<-.52f)
                    position=p
                }
            },{_,_,type,_->if(type==ImpactParticles.Burst.LAUNCH)launches++})
            fun draw(){
                visible.clear()
                art.draw(s,eye,chest,turn,1f,null,null,null,stage=stage)
            }
            s.step(8.6f,Controls());draw()
            assertTrue("surge_pale" in visible && "surge_altar" !in visible)
            s.step(s.windup-s.age,Controls());draw()
            assertTrue("surge_altar" in visible && "surge_pale" !in visible)
            repeat(10){s.step(s.interval,Controls(leanSide=s.side,duck=s.side==0))}
            s.step(.73f,Controls());draw()
            assertTrue("surge_gather" in visible && "surge_cleave" !in visible)
            s.step(RiftTiming.CHARGE-.70f,Controls());draw();draw()
            val source=position
            assertTrue("surge_cleave" in visible)
            s.step(.33f,Controls());draw()
            assertTrue(position.z>source.z+1f)
            assertEquals(stage,"surge_fault" in visible)
            assertEquals(stage,"surge_ink" in visible)
            assertEquals(1,launches)
            assertEquals(10,s.resolved)
            assertEquals(10,s.successes)
            assertTrue(s.splitting && !s.done)
            s.step(2f,Controls());draw()
            assertTrue(s.done && visible.isEmpty())
        }
    }

    @Test fun azureThenScarletHoldTheSealAndFlattenBeforeTheVioletCoreRemains(){
        val s=BossSurge(TrailBoss.ORBIT)
        val centers=mutableMapOf<String,V>()
        val radii=mutableMapOf<String,V>()
        val art=SurgeArt({name,_,p,_,d->centers[name]=p;radii[name]=d},{_,_,_,_->})
        fun draw(t:Float){
            s.step(t-s.age,Controls())
            centers.clear()
            art.draw(s,eye,chest,turn,1f,null,null,null)
        }
        draw(2f)
        assertTrue("surge_azure" in centers && "surge_scarlet" !in centers)
        draw(5.77f)
        assertTrue(centers.getValue("surge_azure").x>.86f)
        assertTrue(centers.getValue("surge_scarlet").x<-.86f)
        assertTrue(radii.getValue("surge_azure").x>.48f)
        draw(6.86f)
        assertTrue(centers.getValue("surge_azure").y>centers.getValue("surge_scarlet").y+.60f)
        draw(OrbitTiming.MERGE+.17f)
        assertTrue("surge_junction" in centers && "surge_splash" in centers)
        val squeezed=radii.getValue("surge_azure")
        assertTrue(squeezed.x<squeezed.y*.6f)
        draw(8.64f)
        assertTrue("surge_purple" in centers && "surge_azure" !in centers && "surge_scarlet" !in centers)
    }

    @Test fun fixedCastSendsOneOrbForwardEvenAsTheFiringArmRecoils(){
        for(stage in listOf(true,false)){
            val s=BossSurge(TrailBoss.ORBIT)
            var tip=V(-.12f,1.62f,-1.47f)
            var orb=V.ZERO
            var ink=false
            val art=SurgeArt({name,_,p,_,_->
                when(name){
                    "surge_purple"->orb=p
                    "surge_ink"->ink=true
                    "surge_eye","surge_glare"->fail("Eyes must stay attached to the puppet")
                }
            },{_,_,_,_->})
            fun draw(){
                ink=false
                art.draw(s,eye,chest,turn,1f,null,null,null,tip,stage)
            }
            s.step(OrbitTiming.FIRE,Controls())
            draw()
            assertEquals(stage,ink)
            assertTrue(OrbitTiming.glare(s))
            assertEquals(0f,(orb-tip).length(),.001f)
            repeat(21){
                val last=orb.z
                tip-=V(0f,0f,.01f)
                s.step(1f/30f,Controls())
                draw()
                assertTrue(orb.z>last)
                assertEquals(0,s.resolved)
            }
            val approaching=orb.z
            s.step(s.windup-s.age,Controls())
            draw()
            assertTrue(orb.z>approaching && orb.z-approaching<.075f)
            assertEquals(SurgeGuideLayout.FX_NEAR,-orb.z-.35f,.001f)
            assertFalse(ink)
        }
    }

    @Test fun singleFlickKeepsOneRotatingCoreThroughAllTenGuards(){
        val s=BossSurge(TrailBoss.ORBIT,seed=51)
        val point=V(-.003f,1.49f,-.94f)
        var blast=V.ZERO
        var seed=V.ZERO
        var firing=0
        var impacts=0
        var cores=0
        var spin=turn
        var center=V.ZERO
        val art=SurgeArt({name,key,p,q,_->
            if(name=="surge_purple"){
                assertEquals("wave0",key)
                spin=q;center=p;cores++
            }
            if(name=="surge_nova")blast=p
            if(name=="surge_lens")seed=p
        },{_,_,type,_->
            if(type==ImpactParticles.Burst.LAUNCH)firing++
            if(type==ImpactParticles.Burst.DEFLECT)impacts++
        })
        fun draw(){
            cores=0
            art.draw(s,eye,chest,turn,1f,null,null,null,point)
            assertEquals(1,cores)
        }
        s.step(11.22f,Controls());draw()
        assertTrue((seed-point).length()<.001f)
        s.step(OrbitTiming.FIRE-s.age,Controls());draw();draw()
        assertTrue((blast-point).length()<.001f)
        assertEquals(1,firing)
        assertEquals(0,s.resolved)
        s.step(s.windup-s.age,Controls());draw()
        assertEquals(0,s.resolved)
        val firstImpact=blast
        assertEquals(SurgeGuideLayout.FX_NEAR,-firstImpact.z-.35f,.001f)
        repeat(10){
            val side=s.guardSide
            val start=spin
            repeat(30){
                s.step(s.interval/30,Controls(leftGuard=side<=0,rightGuard=side>=0))
                draw()
                assertEquals(blast,center)
            }
            assertNotEquals(start,spin)
            draw();draw()
            assertEquals(it+1,impacts)
            assertEquals(0f,blast.x,.001f)
            assertEquals(firstImpact,center)
        }
        assertTrue(s.passed)
    }

    @Test fun onlyAllReturnsInTheWindowCanTakeTheFullGauge(){
        for(n in listOf(0,20,39,40)){
            val s=BossSurge(TrailBoss.ECHO)
            s.step(s.windup,Controls())
            assertEquals(12f,s.span,.001f)
            assertEquals(.25f,s.playerShare,.001f)
            repeat(n){
                val share=s.playerShare
                s.step(.25f,Controls(listOf(Strike(Punch.JAB,Part.CHEST,it%2==0))))
                assertTrue(s.playerShare>share)
                s.step(.3f,Controls(tracked=false))
                assertEquals(s.shareAt(it+1f),s.playerShare,.001f)
            }
            if(!s.passed)s.step(s.span-s.releaseAge+.01f,Controls())
            assertEquals(n==40,s.passed)
            assertEquals(if(n==40)1f else 0f,s.playerShare,0f)
        }
    }

    @Test fun pressureFrontAndBothEndsFollowTheFingerAndTheSameContactInAnyHeading(){
        val s=BossSurge(TrailBoss.ECHO)
        s.step(s.windup+.28f,Controls())
        s.step(.03f,Controls(listOf(Strike(Punch.JAB,Part.CHEST,true))))
        s.step(.19f,Controls())
        for(q in listOf(turn,Quat(0f,.8f,0f,.6f))){
            val pivot=V(.3f,0f,.1f)
            fun pos(p:V)=pivot+q.rotateVector(p)
            val tip=pos(V(.49f,1.42f,-2.55f))
            var launch=V.ZERO
            var violet=V.ZERO
            var blue=V.ZERO
            var blueOrigin=V.ZERO
            var rings=0
            var stage=0
            val art=SurgeArt({name,_,p,rot,scale->
                val half=rot.rotateVector(V(0f,0f,.5f*scale.z))
                when(name){
                    "surge_beam"->{
                        launch=p-half
                        violet=p+half
                        assertTrue(scale.x>.19f && scale.y==scale.x && scale.z>1f)
                    }
                    "surge_counter"->{
                        blue=p+half
                        blueOrigin=p-half
                        assertTrue(scale.x>.17f && scale.z>.50f)
                    }
                    "surge_pressure","surge_backwash"->{
                        val axis=q.rotateVector(V(0f,0f,1f))
                        assertTrue(abs(V.dot(half,axis))>.39f*scale.z)
                        rings++
                    }
                    "surge_deck","surge_debris","surge_abyss"->stage++
                }
            },{_,_,_,_->})
            for(full in listOf(false,true)){
                stage=0
                art.draw(s,pos(eye),pos(chest),q,1f,null,null,null,tip,full)
                assertEquals(if(full)3 else 0,stage)
                assertTrue((tip-launch).length()<.001f)
                assertTrue((blue-violet).length()<.001f)
                // The first push now moves 1/40 of the contested distance.
                assertEquals(s.playerShare,(blue-blueOrigin).length()/(launch-blueOrigin).length(),.001f)
                assertTrue(rings>=2)
            }
        }
    }

    @Test fun castersReturnToReachAndFusionMovesWithTheCaster(){
        for(kind in listOf(TrailBoss.ORBIT,TrailBoss.ECHO)){
            val s=BossSurge(kind)
            fun travel()=SurgePose.stageShift(s,turn,1f)
            assertEquals(0f,travel().length(),.001f)
            s.step(if(kind==TrailBoss.ORBIT)OrbitTiming.MERGE+.18f else s.windup,Controls())
            assertTrue(travel().z<if(kind==TrailBoss.ECHO)-2f else -1f)
            if(kind==TrailBoss.ORBIT){
                var center=V.ZERO
                val art=SurgeArt({name,key,p,_,_->if(name=="surge_purple" && key=="wave0")center=p},{_,_,_,_->})
                art.draw(s,eye,chest,turn,1f,null,null,null)
                assertTrue(center.z-chest.z-travel().z in .60f.. .64f)
                val far=travel().z
                for(t in listOf(9.98f,11f,OrbitTiming.FLICK,OrbitTiming.FIRE)){
                    s.step(t-s.age,Controls())
                    assertEquals(far,travel().z,.0001f)
                }
                s.step(14.3f-s.age,Controls())
                assertTrue(travel().z<far)
            }
            while(!s.done)s.step(.05f,Controls())
            assertEquals(0f,travel().length(),.001f)
        }
    }

    @Test fun retreatPushesSceneryOutWithoutEditingThePhysicalBoundary(){
        val plan=ArenaBoundary.create(Footprint(0f,0f),emptyList(),emptyList(),null)
        val edges=plan.borders.toList()
        val fence=RingExclusion()
        fence.update(plan,V.ZERO,turn)
        val before=fence.requiredRadius
        val model=V(.85f,1f,.01f)
        fun clearance()=fence.outwardFactor(model,.1f,.1f,true)
        val initial=clearance()
        for(extra in listOf(1.96f,3.35f)){
            fence.update(plan,V.ZERO,turn,extra)
            val revision=fence.revision
            assertEquals(before+extra,fence.requiredRadius,.0001f)
            assertTrue(clearance()>initial)
            fence.update(plan,V.ZERO,turn,extra)
            assertEquals(revision,fence.revision)
        }
        fence.update(plan,V.ZERO,turn)
        assertEquals(before,fence.requiredRadius,0f)
        assertEquals(initial,clearance(),0f)
        assertEquals(edges,plan.borders.toList())
    }

    @Test fun echoSeedFollowsTheFingerBeforeTheDuet(){
        val s=BossSurge(TrailBoss.ECHO)
        s.step(1.1f,Controls())
        val tip=V(-.32f,1.44f,-.60f)
        var seed=V.ZERO
        val art=SurgeArt({name,key,p,_,_->if(name=="surge_seed" && key=="wave3")seed=p},{_,_,_,_->})
        art.draw(s,eye,chest,turn,1f,null,null,null,tip)
        assertEquals(tip.x,seed.x,.001f)
        assertEquals(tip.z,seed.z,.001f)
        assertTrue(seed.y-tip.y in .07f.. .10f)
    }
}
