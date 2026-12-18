package dev.naiquan

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3 as V
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

/** A counter belongs to the visit, not to the current menu revision or rack.
 * Stock changes, checking gear and the theft animation all retain the pose. */
internal class TrailTablePlacement {
    private var shop:TrailNode?=null
    var origin=V.ZERO; private set
    var facing=stageYaw(0f); private set
    var scale=1f; private set

    val hasShop get()=shop!=null
    fun invalidateOrigin(){ shop=null }
    fun place(room:TrailNode?,eye:V,view:Quat,offset:Quat,reach:Float){
        if(shop!=null && shop===room)return
        shop=room?.takeIf{it.kind==TrailKind.SHOP}
        origin=eye
        facing=view*offset
        scale=(reach/.58f).coerceIn(.76f,1.1f)
    }
}

/**
 * The event diorama shares the ring's world, actor and pooled mesh instances.
 * Shops and loot take centre stage. Only rest, forge and story encounters
 * retain an offset to make space for their choices. Don't track head yaw.
 *
 * Local metres, +Z toward the player. The tabletop is at -.315, the stands
 * end at -.255, and 90 mm goods hover 15 mm above them. The nearest edge of
 * a stand clears the confirmation tray by 22 mm. See tools/station_counter.py.
 */
internal class TrailScene(private val g:Club,private val prop:(String,String)->Entity){
    private val hand=TrailSceneInput()
    private val run get()=g.trail
    private var prepared=false
    private var rack:TrailRack?=null
    private var seen:TrailNode?=null
    private var escaped:TrailNode?=null
    private var arrived=0f
    private var escapeAt=-10f
    private var struck=-10f
    private var hitSide=1
    private var oldHeld=-1
    private var forgeRelease=-1
    private var swingAt=0f
    private val positions=ArrayList<V>(4)
    private val placement=TrailTablePlacement()
    private val facing get()=placement.facing
    private val origin get()=placement.origin
    private val scale get()=placement.scale
    private val tableAngle=stageYaw(-.425f)
    private val controllerAngle=stageYaw(-.55f)
    private val straight=stageYaw(0f)
    private var flight=-1
    private var flightOrigin=V.ZERO
    private var flightRotation=tableAngle
    private var velocity=V.ZERO
    private var lastRage=-1f
    private val lying=tilt(-1.5707963f)
    private val slotKeys=Array(4){ "tt:slot:$it" }
    private val rimKeys=Array(4){ "tt:rim:$it" }
    private val standKeys=Array(4){ "tt:foot:$it" }
    private val trailKeys=Array(6){"tt:trail:$it"}
    private val dustKeys=Array(8){"tt:dust:$it"}
    var heldIndex by mutableIntStateOf(-1)
        private set
    private val focus=ShelfFocus()
    private var tagKey=-1
    private var receipt:GoodsLabel?=null
    private var soldAt=-10f
    fun showReceipt(sale:GoodsLabel){
        receipt=sale
        soldAt=g.time
    }
    var tag by mutableStateOf<GoodsLabel?>(null)
        private set
    var tagAnchor:V?=null
        private set
    var focusedIndex by mutableIntStateOf(-1)
        private set

    private fun clearLabel(){
        focus.reset()
        tag=null
        tagKey=-1
        focusedIndex=-1
        tagAnchor=null
    }

    private val kind:TrailKind? get()=when(run.stage){
        TrailStage.REWARD -> TrailKind.CACHE
        TrailStage.NODE -> run.node?.takeUnless{it.isFight || run.robbery && !g.masterAngry}?.kind
        else -> null
    }
    val active:Boolean get()=g.page==Page.TRAIL && prepared && !g.loading &&
        g.error.isEmpty() && g.motion.headValid && (g.masterAngry || g.menuVoice.trailPanel.isEmpty()) && kind!=null
    val actorVisible:Boolean get()=active && (kind==TrailKind.EVENT ||
        kind==TrailKind.SHOP && (!run.robbed || escaped!==run.node || g.time-escapeAt<1.04f))

    suspend fun prepare(templates:MutableMap<String,Entity>){
        if(prepared)return
        // Preload once, including stock which can change without leaving Page.TRAIL.
        val names=listOf("tt_set_shop","tt_set_cache","tt_set_rest","tt_set_event","tt_set_forge",
            "tt_counter","tt_dish","tt_stand","tt_anvil","tt_master","tt_abacus","tt_collar",
            "tt_lid","tt_chest")+TablePiece.entries.map{it.mesh}
        for(group in names.filterNot{it in templates}.chunked(3))coroutineScope {
            for(name in group)launch { templates[name]=Entity.loadSuspend("asset://arena/$name.glb") }
        }
        prepared=true
    }

    private fun tilt(a:Float)=Quat(sin(a*.5f),0f,0f,cos(a*.5f))
    private fun at(x:Float,y:Float,z:Float)=origin+facing.rotateVector(V(x,y,z)*scale)
    private fun model(mesh:String,p:V,q:Quat=facing,k:Float=1f,key:String=mesh){
        prop(mesh,key).stageAt(p,q,k*scale)
    }

    private fun release(){
        clearLabel()
        hand.reset()
        heldIndex=-1
        oldHeld=-1
        forgeRelease=-1
    }

    private fun setup():TrailRack {
        val next=TrailRack(run)
        rack=next
        release()
        if(seen!==next.room){
            receipt=null
            arrived=g.time
            seen=next.room
            struck=-10f
            lastRage=-1f
            flight=-1
        }
        if(next.kind==TrailKind.SHOP && run.robbed && escaped!==next.room){
            escaped=next.room
            escapeAt=g.time
        }
        return next
    }

    fun invalidateOrigin(){ placement.invalidateOrigin() }

    fun draw(dt:Float,eye:V,view:Quat,rig:FrogRig){
        if(!active){
            receipt=null
            if(rack!=null){
                rack=null
                release()
                if(!g.masterAngry){
                    flight=-1
                    lastRage=-1f
                    struck=-10f
                }
            }
            return
        }
        if(dt<=0f)return
        val angry=g.masterAngry
        val list=rack?.takeIf{it.matches(run) || angry && it.room===run.node} ?: setup()
        val rage=if(angry)g.masterRage else -1f
        val m=g.motion
        if(heldIndex<0 || m.originChanged){
            val pad=m.controllers && (m.leftController || m.left==null) && (m.rightController || m.right==null)
            val offset=when{
                list.kind==TrailKind.SHOP || list.isLoot -> straight
                pad -> controllerAngle
                else -> tableAngle
            }
            placement.place(list.room,eye,view,offset,m.reach)
            if(!angry)flight=-1
        }
        val aftershock=((rage-.51f)/.155f).coerceIn(0f,1f)
        val knock=if(aftershock in .001f.. .999f)sin(3.14159f*aftershock) else 0f
        val shake=-.011f*sin(18f*aftershock)*(1f-aftershock)
        val t=g.time-arrived
        val opening=if(list.isLoot)soften(t/.56f) else 1f
        val smith=list.kind==TrailKind.FORGE
        model(list.setName,origin)
        if(angry && rage>=MasterFlip.LIFT){
            // The robbery was committed before the animation. Neither the
            // tumbling stock nor a stray pinch can transact or trigger it again.
            actor(rig,list,shake)
            flipCounter(list,rage)
            lastRage=rage
            return
        }
        model("tt_counter",at(0f,shake,0f))
        if(list.isLoot){
            model("tt_chest",at(0f,-.265f,0f))
            model("tt_lid",at(0f,-.26f,-.556f),facing*tilt(-1.95f*opening))
        }
        val target=at(0f,if(smith)-.230f else -.28f,-.335f)
        model(if(smith)"tt_anvil" else "tt_dish",at(0f,-.315f+shake,-.335f))
        if(actorVisible)actor(rig,list,shake)
        if(list.story!=null)showpiece(list.story)
        val p=list.picks
        positions.clear()
        for(i in p.indices){
            val x=(i-.5f*(p.size-1))*.119f
            val y=-.195f+.005f*sin(3f*g.time+.84f*i)+knock*(.042f+.018f*(i%2))
            positions.add(at(x,y,-.492f))
            if(!list.isLoot)model("tt_stand",at(x,-.315f+shake,-.492f),key=standKeys[i])
        }
        // Use the animated face surface. Contact is measured at the palm or
        // controller grip, about a fist's depth behind the knuckles.
        val master=if(list.kind==TrailKind.SHOP && !run.robbed && !run.legacy && !run.robbery)
            rig.surface(Part.HEAD)?.plus(facing.rotateVector(V(0f,0f,.08f)*scale)) else null
        val result=when{
            angry -> -1
            g.arena.keys.systemOverlay || opening<.96f -> {release();-1}
            forgeRelease>=0 -> -1
            else -> hand.update(g,dt,list,positions,target,master,scale)
        }
        lastRage=rage
        if((result==-3 || result==-4) && master!=null){
            flight=if(result==-4)hand.thrownIndex else oldHeld
            flightOrigin=hand.throwOrigin ?: flightOrigin
            velocity=hand.throwVelocity ?: V.ZERO
            // Bank provocation immediately. The throw and the master's response
            // share the pausable encounter clock, never a sale/commit timer.
            release()
            g.provokeMaster(thrown=result==-4)
        }else if(result==-2 && master!=null){
            struck=g.time
            hitSide=hand.strikeSide
            rig.impact("head",.55f,hitSide)
            g.audio.play("hit",.42f)
            g.hitMaster()
            if(g.masterAngry)release()
        }
        if(result>=0){
            if(p.getOrNull(result)?.available!=true){
                g.audio.play("boing",.4f,.76f)
            }else if(smith){
                swingAt=g.time
                forgeRelease=result
            }else{
                g.trailAction { list.resolve(this,result) }
                g.audio.play("boing",.28f,1.55f)
                release()
                return
            }
        }
        val held=if(forgeRelease>=0)forgeRelease else hand.heldIndex
        if(held>=0 && oldHeld!=held)g.audio.play("boing",.21f,1.36f)
        oldHeld=held
        heldIndex=held
        val ok=p.getOrNull(held)?.available==true
        val over=hand.confirmHover || forgeRelease>=0
        if(held>=0 || g.time-soldAt>1.15f || g.masterAngry)receipt=null
        if(g.masterAngry || g.arena.keys.systemOverlay || opening<.96f || forgeRelease>=0)clearLabel()
        else if(receipt!=null){
            tag=receipt
            tagKey=-2
            tagAnchor=target
            focusedIndex=-1
        }
        else {
            val index=focus.pick(positions,held,hand.hoverIndex,m.gazeOrigin,m.gaze,scale,dt)
            focusedIndex=index
            // The immutable rack changes on every purchase or refresh. Only
            // recompose when selection or the release action actually changes.
            val selection=if(index<0)-1 else 4*index+(if(held<0)0 else if(over)2 else 1)
            if(selection!=tagKey){
                tagKey=selection
                if(over && ok)g.audio.play("boing",.15f,1.20f)
                tag=if(index<0)null else merchandiseLabel(run,list,index,held>=0,over,g.book.readRings)
            }
            tagAnchor=if(held>=0)hand.heldPosition else positions.getOrNull(index)
        }
        val hue=when{angry->"red";receipt!=null->"gold";held<0->"aqua";!ok->"red";over->"gold";else->"aqua"}
        model(hue,at(0f,(if(smith)-.26f else -.296f)+shake,-.335f),facing*lying*stageBank(.63f*g.time),
            (if(smith).049f else if(held<0).07f else .094f)+.002f*sin(g.time*6f),"tt:tray")
        for(i in p.indices){
            val pick=p[i]
            val hover=i==focusedIndex || held==i
            val rim=when{
                !pick.available && hover -> "red"
                hover -> "aqua"
                pick.rarity==TrailRarity.LEGENDARY -> "gold"
                pick.rarity==TrailRarity.RARE -> "violet"
                else -> "pearl"
            }
            val pos=positions[i]
            model(rim,pos-V.UP*(.056f*scale),facing*lying,if(hover).046f else .039f,rimKeys[i])
            if(opening<.1f)continue
            if(i==flight && rage<.33f){
                reclaim(pick.piece,i,pos,rage.coerceAtLeast(0f))
                continue
            }
            val lifted=held==i
            val spot=when{
                !lifted -> pos-V.UP*(.06f*scale*(1f-opening))
                forgeRelease>=0 -> target
                else -> hand.heldPosition ?: pos
            }
            val rot=if(lifted)(hand.heldRotation?.times(facing) ?: facing)
                else facing*stageYaw(.26f*sin(1.66f*g.time+i))*tilt(-.13f+knock*.57f)
            if(lifted){
                flightOrigin=spot
                flightRotation=rot
            }
            val size=when{
                forgeRelease==i -> .82f
                lifted && !over -> 1.28f
                hover -> 1.08f
                else -> 1f
            }
            model(pick.piece.mesh,spot,rot,size*opening,slotKeys[i])
            if(lifted && ok && !over){
                // Directional beads guide both a ray-grab and a real hand to the same tray.
                for(j in trailKeys.indices){
                    val u=(j+(g.time*3f)%1f)/trailKeys.size
                    model("gemaqua",spot+(target-spot)*u+V.UP*(.036f*scale*sin(3.14159f*u)),
                        k=.06f+u*.08f,key=trailKeys[j])
                }
            }
        }
        if(smith)forge(list,target)
        else if(list.kind==TrailKind.REST)steam()
        else if(list.isLoot && t<1.26f)sparks(at(0f,-.204f,-.47f),t/1.26f)
    }

    private fun flipCounter(list:TrailRack,rage:Float){
        val t=MasterFlip.toss(rage)
        if(lastRage<MasterFlip.LIFT)g.audio.play("air",.59f,.70f)
        val floor=((if(g.scanned)g.floor-origin.y else -g.motion.height)/scale).coerceIn(-2.65f,-.97f)
        val hit=MasterFlip.impact(floor)
        if(MasterFlip.toss(lastRage)<hit && t>=hit){
            g.audio.play("plate",.49f,.72f)
            g.audio.play("boom",.35f,.68f)
        }
        val arc=MasterFlip.counter(t.coerceAtMost(hit))
        val turn=(t/hit).coerceAtMost(1f)
        val rebound=((t-hit)/.16f).coerceIn(0f,1f)
        val hop=4f*rebound*(1f-rebound)
        val roll=stageBank(-3.14159f*turn-.047f*hop)*tilt(-.14f*sin(3.14159f*turn))
        val v=arc+V(.06f*rebound,.054f*hop,0f)-roll.rotateVector(MasterFlip.pivot)
        model("tt_counter",at(v.x,v.y,v.z),facing*roll)
        if(rebound>0f && rebound<1f)sparks(at(arc.x,floor+.01f,arc.z),rebound)
        if(t>=1f)return
        fun fly(mesh:String,x:Float,y:Float,z:Float,i:Int,q:Quat,key:String=mesh,size:Float=1f){
            val d=MasterFlip.debris(t,x,i)
            val visible=soften((y+d.y-floor)/.135f)*(1f-soften((t-.91f)/.09f))
            if(visible>.01f)model(mesh,at(x+d.x,y+d.y,z+d.z),q,size*visible,key)
        }
        fly("tt_dish",0f,-.315f,-.335f,1,facing*tilt(-9f*t))
        fly("tt_abacus",.361f,-.158f,-.653f,3,
            facing*stageBank(.19f-8f*t)*tilt(-.45f+5f*t),size=.50f)
        for(i in list.picks.indices){
            val x=(i-.5f*(list.picks.size-1))*.119f
            val q=facing*stageBank(-(4+i)*t)*tilt((6f+i)*t)
            fly("tt_stand",x,-.324f,-.492f,i,q,key=standKeys[i])
            fly(list.picks[i].piece.mesh,x,if(i%2==0)-.159f else -.144f,-.492f,i+1,
                q*tilt(.34f+3f*t),key=slotKeys[i])
        }
    }

    /** Unpaid goods belong to the same shop after a win. Follow the measured
     * release vector briefly before the item's brass seal pulls it back. */
    private fun reclaim(piece:TablePiece,index:Int,slot:V,rage:Float){
        val thrown=run.provocation==MasterCause.THROW
        val t=if(thrown).36f*(rage/.14f).coerceAtMost(1f) else 0f
        val speed=velocity.length()
        val v=if(speed>3.2f)velocity*(3.2f/speed) else velocity
        val free=flightOrigin+v*t-V.UP*(4.905f*t*t)
        val pull=soften((rage-.14f)/.19f)
        val pos=free+(slot-free)*pull+V.UP*(.127f*scale*sin(3.14159f*pull))
        val q=if(pull<.92f)flightRotation*tilt(13f*t)*stageBank(7f*t) else facing
        // A thrown object near the eyes must not cross the near clip plane.
        if(V.distance(pos,g.motion.head)<.17f)return
        model(piece.mesh,pos,q,1.28f-.28f*pull,slotKeys[index])
        if(pull>.01f)model("rush_orbit",pos,facing*stageBank(-9f*pull),.062f,"tt:recall")
    }

    private fun forge(list:TrailRack,at:V){
        val swing=if(forgeRelease>=0)soften((g.time-swingAt)/.24f) else 0f
        val q=facing*stageBank(.71f-1.36f*swing)
        val spot=at+facing.rotateVector(V(.164f-.14f*swing,.177f-.136f*swing,0f)*scale)
        model(TablePiece.HAMMER.mesh,spot,q,1.5f,"tt:smith")
        if(forgeRelease>=0 && swing>=1f){
            sparks(at,(g.time-swingAt-.24f)/.17f)
            if(g.time-swingAt>=.40f){
                val selected=forgeRelease
                release()
                g.audio.play("bell",.6f)
                g.trailAction { list.resolve(this,selected) }
            }
        }
    }

    private fun sparks(from:V,t:Float){
        for(i in dustKeys.indices){
            val a=.7854f*i
            val d=t*(.15f+.03f*(i%3))
            val pos=from+facing.rotateVector(V(cos(a)*d,.19f*t*(1f-t)+.046f,sin(a)*d)*scale)
            model(if(i%2==0)"gempearl" else "gemaqua",pos,k=.26f*(1f-t.coerceIn(0f,.99f)),key=dustKeys[i])
        }
    }

    private fun steam(){
        if(heldIndex==0)return
        for(i in 0..4){
            val u=(.83f*g.time+i*.2f)%1f
            model("gempearl",at(-.119f+.016f*sin(4f*u+g.time),-.149f+.13f*u,-.49f),
                k=.06f+.09f*(1f-u),key=dustKeys[i])
        }
    }

    private fun showpiece(story:TableStory){
        val clock=g.time
        val trophy=at(.177f,.015f+.024f*sin(clock*2.44f),-.735f)
        model(story.piece.mesh,trophy,facing*stageYaw(.46f*sin(clock*1.84f)),2.16f,"tt:hero")
        model("rush_orbit",trophy,facing*tilt(-1.14f)*stageBank(clock*1.85f),.114f,"tt:orbit")
        if(story.piece==TablePiece.FISH){
            for(i in 0..3)model("aqua",trophy-V.UP*(scale*(.068f+.035f*i)),
                facing*lying*stageBank(clock*2.1f+i),.078f-.011f*i,"tt:cascade$i")
        }
    }

    private fun actor(rig:FrogRig,list:TrailRack,shake:Float){
        val merchant=list.kind==TrailKind.SHOP
        val form=list.story?.host ?: 1
        rig.coverage=null;rig.feint=0f;rig.brace=0f;rig.pressure=0f;rig.stride=0f
        rig.awake=0f
        rig.pointAt=null;rig.fistAt=null
        rig.equip(-1,0,0)
        rig.root.stageShow(true)
        val since=g.time-struck
        val recoil=if(since<.42f)sin(since*7.48f) else 0f
        val leaving=merchant && run.robbed
        val escape=if(leaving)soften((g.time-escapeAt)/1.04f) else 0f
        val runBounce=sin(escape*15.7f)
        val duck=if(leaving).038f*runBounce else 0f
        val x=if(merchant).39f*escape else -.122f
        val depth=if(merchant)-.807f-.228f*escape-.055f*recoil else -.931f
        val size=if(merchant).55f-.49f*escape else .415f
        val y=if(merchant)-.745f+duck+.017f*recoil else if(form==4)-.431f else -.613f
        val turn=facing*stageYaw(-1.08f*escape+if(merchant)0f else .12f)*stageBank(.034f*runBounce)
        rig.root.stageAt(at(x,y,depth),turn,size*scale)
        val pose=when{
            leaving->"stun"
            since<.4f -> "hit"
            merchant && run.warnings==2 -> "guard"
            merchant && since<1.18f -> "laugh"
            else -> "idle"
        }
        if(merchant && g.masterAngry)challenge(rig,shake)
        else rig.pose(form,g.time,pose,(since/.40f).coerceIn(0f,1f),hitSide,.55f,zone="head")
        if(!merchant)return
        val s=size*scale
        outfit(rig,s)
        rig.surface(Part.CHEST)?.let{
            prop("tt_collar","tt:collar").stageAt(it,rig.orbitFacing()?:turn,s)
        }
        val board=if(leaving)rig.surface(Part.CHEST)?.plus(turn.rotateVector(V(0f,-.138f,.22f)*s)) else null
        if(board!=null)prop("tt_abacus","tt:abacus").stageAt(board,turn,s)
        else if(!g.masterAngry || g.masterRage<MasterFlip.LIFT){
            val u=if(g.masterAngry)((g.masterRage-.51f)/.24f).coerceIn(0f,1f) else 0f
            val jump=sin(3.14159f*u)
            val aside=if(g.masterAngry)soften(g.masterRage/.23f) else 0f
            model("tt_abacus",at(.314f+.047f*aside,-.23f+.118f*jump,-.653f),
                facing*stageBank(-.17f+.59f*jump)*tilt(-.45f),.50f)
        }
        if(since<.35f)sparks(at(0f,.014f,-.585f),since/.35f)
    }

    /** Script the existing two-arm IK and face rig, independent of player input.
     * Surprise, compression, overhead wind-up, double counter slam and guard. */
    private fun challenge(rig:FrogRig,shake:Float){
        val u=g.masterRage
        val glare=soften((u-.10f)/.11f)
        val wind=soften((u-.23f)/.195f)
        val slam=soften((u-.43f)/.08f)
        val ready=soften((u-.59f)/.21f)
        val lift=wind-slam
        val down=slam-ready
        val bob=sin(18f*u)*ready
        val press=(.21f*down-.11f*lift+.072f*glare+.017f*bob)
        val squint=.21f*glare+.34f*down
        // Catch the near lip after the slam, fling to the shopkeeper's left
        // (player's right), then bring the elbows back into fighting guard.
        val wide=.672f*(slam*(1f-slam)+ready*(1f-ready))
        val rise=.30f*ready*(1f-ready)+shake*down/.55f
        val heave=soften((u-.535f)/.115f)*(1f-soften((u-.65f)/.145f))
        fun handAt(side:Float)=V(
            side*(.395f+.085f*lift+.066f*down-.135f*ready+wide)+.225f*heave,
            .92f+.53f*lift-.067f*down+ready*(.241f+.037f*side)+.021f*bob+rise+heave*(.34f-.12f*side),
            .344f+.025f*lift+.353f*down+ready*(.143f+.052f*side))
        rig.mirrorLeft=handAt(-1f)
        rig.mirrorRight=handAt(1f)
        rig.mirrorLeftPaw=null
        rig.mirrorRightPaw=null
        rig.mirrorLeftClosed=glare>.3f
        rig.mirrorRightClosed=glare>.3f
        rig.legs=MirrorLegs.rest
        rig.mirrorSquat=0f
        rig.headPitch=press
        rig.headYaw=-.104f*ready
        rig.headRoll=.108f*(1f-glare)+.026f*sin(81f*u)*down
        rig.expression=MirrorExpression(anger=glare,blinkLeft=squint,blinkRight=squint,
            surprise=1f-glare,jawOpen=.21f*(1f-glare)+.47f*down+.18f*ready)
        rig.pose(1,g.time,"mirror")
        rig.mirrorLeft=null;rig.mirrorRight=null
        rig.mirrorLeftClosed=false;rig.mirrorRightClosed=false
        rig.headPitch=0f;rig.headRoll=0f;rig.headYaw=0f
        rig.expression=null
        if(lastRage<.16f && u>=.16f)g.audio.play("bass",.43f,.76f)
        if(lastRage<.51f && u>=.51f){
            g.audio.play("boom",.63f,.83f)
            g.audio.play("crack",.36f,1.19f)
        }
        if(glare<.01f)return
        val flare=glare*(1f+.12f*sin(39f*u))
        model("rush_red",at(0f,-.074f,-.905f),facing*stageBank(-8f*u),.316f*flare,"tt:red")
        model("mood_vein",at(.128f,.062f-.07f*press,-.646f),facing*stageBank(-.24f),
            .052f*flare,"tt:vein")
        for(s in -1..1 step 2){
            model("mood_heat",at(.194f*s,-.147f,-.759f),facing*stageBank(-.36f*s),
                .18f*flare,"tt:heat$s")
            val puff=((u-.10f)*4.5f)%1f
            model("mood_breath",at((.123f+.144f*puff)*s,.006f+.18f*puff*puff,-.70f),
                facing*stageBank(.58f*s*puff),.086f*glare*sin(3.14159f*puff).coerceAtLeast(.01f),"tt:puff$s")
            rig.eyeLocation(s)?.let{eye->
                val q=rig.orbitFacing() ?: facing
                model("gemred",eye+q.rotateVector(V(0f,0f,.065f)*scale),q,.26f*flare,"tt:eye$s")
            }
            val pulse=(u-.51f)/.16f
            if(pulse in 0f..1f){
                val hit=at(.254f*s,-.306f+shake,-.424f)
                model("rush_orbit",hit,facing*lying*stageBank(8f*pulse),.05f+.139f*pulse,"tt:bump$s")
                for(i in 0..5){
                    val a=1.0472f*i
                    val p=V(cos(a)*.142f*pulse,.74f*pulse*(1f-pulse),sin(a)*.108f*pulse)
                    model(if(i%2==0)"gempearl" else "gemred",hit+facing.rotateVector(p*scale),
                        k=.35f*(1f-pulse).coerceAtLeast(.01f),key="tt:slam$s:$i")
                }
            }
        }
    }

    /** Use the deformed rig socket in both rooms. The glasses and cap are
     * cosmetic and never change the fighter's weak points or collision size. */
    private fun outfit(rig:FrogRig,size:Float){
        val l=rig.eyeLocation(-1) ?: return
        val r=rig.eyeLocation(1) ?: return
        val q=rig.orbitFacing() ?: return
        prop("tt_master","tt:hat").stageAt((l+r)*.5f,q,size)
    }

    /** Blend from the same world-locked shop actor. The combat pose is
     * authoritative by the time the input barrier opens. */
    fun landMaster(f:Fight,rig:FrogRig,feet:V,turn:Quat,combatSize:Float):Float{
        if(!placement.hasShop){
            rig.root.stageAt(feet,turn,combatSize)
            return combatSize
        }
        val t=soften(1f-f.resumeLeft/MasterFlip.LANDING)
        val size=.55f*scale+(combatSize-.55f*scale)*t
        val pos=MasterFlip.leap(at(0f,-.745f,-.807f),feet,g.motion.head,t)
        rig.root.stageAt(pos,Quat.nlerp(facing,turn,t)*tilt(.17f*sin(3.14159f*t)),size)
        return size
    }

    fun drawMasterFight(f:Fight,rig:FrogRig,size:Float){
        if(prepared && f.trail?.master==true && rig.root.selfEnabled)outfit(rig,size)
    }
}
