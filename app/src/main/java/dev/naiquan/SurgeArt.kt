package dev.naiquan

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3 as V
import dev.naiquan.ImpactParticles.Burst
import dev.naiquan.ImpactParticles.Tint
import kotlin.math.*

/** All instances come from the arena pool. The cut plane is committed once,
 * so it cannot drift sideways with a successful dodge. Only the source of a
 * technique follows the animated palms. The view itself is never transformed. */
internal class SurgeArt(
    private val put:(String,String,V,Quat,V)->Unit,
    private val emit:(V,V,Burst,Tint)->Unit
) {
    companion object {
        fun assets(kind:TrailBoss)=when(kind){
            TrailBoss.ORBIT->arrayOf("surge_blue","surge_red","surge_purple","surge_halo","surge_arcs",
                "surge_azure","surge_scarlet","surge_tide","surge_flame","surge_splash","surge_junction",
                "surge_lens","surge_iris","surge_nova","surge_void","surge_glacier","surge_ink",
                "surge_implosion","surge_orbit_embers")
            TrailBoss.RIFT->arrayOf("surge_cut","surge_seal","surge_altar","surge_storm",
                "surge_pale","surge_night","surge_gates","surge_ash","surge_gather",
                "surge_streaks","surge_cleave","surge_fault","surge_rubble","surge_ink","surge_sever_l","surge_sever_r",
                "surge_altar_l","surge_altar_r","surge_night_l","surge_night_r")
            TrailBoss.ECHO->arrayOf("surge_beam","surge_counter","surge_seed","surge_wake","surge_bloom",
                "surge_clash","surge_shards","surge_abyss","surge_rupture",
                "surge_deck","surge_debris","surge_pressure","surge_backwash","surge_overload","surge_echo_embers")
        }
    }
    private var owner:BossSurge?=null
    private var origin=V.ZERO
    private var aim=V.ZERO
    private var front=V.ZERO
    private var rot=Quat(0f,0f,0f,1f)
    private var k=1f
    private var muzzle:V?=null
    private var lastAge=-1f
    private var responses=0
    private var nearest=0f
    private val slots=Array(12){"wave$it"}
    private val cuts=floatArrayOf(.61f,1.02f,.36f,.92f,.52f,.81f)

    fun reset(){owner=null}
    private fun roll(a:Float)=Quat(0f,0f,sin(a*.5f),cos(a*.5f))
    private fun pitch(a:Float)=Quat(sin(a*.5f),0f,0f,cos(a*.5f))
    private fun yaw(a:Float)=Quat(0f,sin(a*.5f),0f,cos(a*.5f))
    private fun ease(t:Float,a:Float,b:Float):Float{
        val u=((t-a)/(b-a)).coerceIn(0f,1f)
        return u*u*(3f-2f*u)
    }
    private fun mix(a:V,b:V,t:Float)=a+(b-a)*t
    private fun offset(x:Float,y:Float,z:Float)=rot.rotateVector(V(x,y,z)*k)
    private fun point(x:Float,y:Float,z:Float)=origin+offset(x,y,z)
    private fun safe(p:V,r:Float=0f)=p-front*max(0f,V.dot(p,front)+r-nearest)
    private fun ball(name:String,i:Int,p:V,r:Float,a:Float,tilt:Float=.23f){
        if(r<.002f)return
        val radius=k*r
        put(name,slots[i],safe(p,radius),rot*roll(a)*pitch(tilt),V(radius,radius,radius))
    }
    private fun halo(i:Int,p:V,r:Float,a:Float,tilt:Float=0f){
        if(r<.008f)return
        val radius=k*r
        val name=if(owner?.kind==TrailBoss.ECHO)"surge_wake" else "surge_halo"
        put(name,slots[i],safe(p,radius*abs(sin(tilt))),rot*roll(a)*pitch(tilt),
            V(radius,radius,radius))
    }
    /** The barrel and its travelling compression fronts share the same
     * local Z axis. Both ends are already constrained to the safe lane. */
    private fun beam(i:Int,from:V,to:V,r:Float,spin:Float,phase:Float,counter:Boolean=false){
        val d=to-from
        val len=d.length()
        if(len<.014f || r<.002f)return
        val axis=yaw(atan2(d.x,d.z))*pitch(-asin((d.y/len).coerceIn(-1f,1f)))
        val radius=min(k*r,min(nearest-V.dot(from,front),nearest-V.dot(to,front)))
        if(radius<.002f)return
        put(if(counter)"surge_counter" else "surge_beam",slots[i],(from+to)*.5f,
            axis*roll(spin),V(radius,radius,len))
        val count=if(len>1.28f*k)3 else 2
        for(j in 0 until count){
            // Fixed spacing in phase, so a shortened beam sheds rather than
            // teleports its last front as punches change the contact point.
            val u=(phase+j/3f)%1f
            val center=from+d*u
            val envelope=ease(u,0f,.16f)*(1f-ease(u,.79f,1f))
            val wide=min(min(radius*(1.21f+.79f*u),len*.82f),
                (nearest-V.dot(center,front))*.89f)*envelope
            if(wide<radius*.64f)continue
            put(if(counter)"surge_backwash" else "surge_pressure",slots[j],center,
                axis*roll(spin*.52f+j*2.4f),V(wide,wide,wide))
        }
    }
    private fun burst(p:V,d:V,b:Burst,t:Tint)=emit(safe(p,.11f),d,b,t)
    private fun crossed(s:BossSurge,time:Float)=lastAge<time && s.age>=time
    private fun periodic(s:BossSurge,period:Float)=
        s.age>lastAge && floor(s.age/period)>floor(lastAge/period)

    private fun anchor(s:BossSurge,eye:V,chest:V,turn:Quat,size:Float){
        val thrown=s.kind==TrailBoss.RIFT && s.settling
        if(owner!==s || !thrown && ((chest-origin).length()>.55f || (eye-aim).length()>.56f)){
            if(owner!==s){lastAge=-1f;responses=0;hinge=null}
            muzzle=null
            owner=s;origin=chest;rot=turn;k=size
            front=turn.rotateVector(V(0f,0f,1f))
            aim=eye
        }
        // Reserve the near layer for the actionable ring and time strip.
        // Ease out before the final burst or split, after scoring has closed.
        val reserve=ease(s.releaseAge,-.42f,0f)*(1f-ease(s.finaleAge,0f,.33f))
        nearest=V.dot(eye,front)-(.36f+(SurgeGuideLayout.FX_NEAR-.36f)*reserve)
    }

    fun draw(s:BossSurge,eye:V,chest:V,turn:Quat,size:Float,left:V?,right:V?,partner:V?,
             finger:V?=null,stage:Boolean=true){
        if(s.done || s.retreating)return
        if(s.kind==TrailBoss.RIFT)shrine(s,eye,chest,turn,size) else anchor(s,eye,chest,turn,size)
        when(s.kind){
            TrailBoss.RIFT->{
                val seal=altar.feet+altar.rotation.rotateVector(V(0f,1.12f,.44f)*altar.size)
                rift(s,left?:seal,right?:seal,stage)
            }
            TrailBoss.ORBIT->{
                val shift=SurgePose.stageShift(s,turn,size)
                orbit(s,left?:point(-.26f,.04f,.32f)+shift,right?:point(.26f,.04f,.32f)+shift,
                    shift,finger,stage)
            }
            TrailBoss.ECHO->echo(s,partner,finger,stage)
        }
        lastAge=s.age;responses=s.resolved
    }

    private fun cut(i:Int,p:V,angle:Float,length:Float,width:Float,axis:Quat=rot){
        if(length<.012f || width<.008f)return
        put("surge_cut",slots[i],safe(p,.075f),axis*roll(angle),V(length*k,width*k,width*k))
    }

    // The altar's top pivot and the frog's feet use the very same world
    // transform. Retain the initial heading through all ten lateral moves.
    internal class Altar {
        var feet=V.ZERO
        var roof=V.ZERO
        var opening=0f
        var rotation=Quat(0f,0f,0f,1f)
        var size=1f
        var amount=0f
    }
    private val altar=Altar()
    private var hinge:V?=null
    private var cutYaw=0f
    private val bladeTilt=.098f // tools/rift_aperture.py
    fun shrine(s:BossSurge,eye:V,chest:V,turn:Quat,size:Float):Altar {
        anchor(s,eye,chest,turn,size)
        val rise=ease(s.age,RiftTiming.RISE,RiftTiming.ALTAR_READY)
        val step=ease(s.age,5.94f,8.97f)
        val drop=1f-ease(s.outro,0f,1f)
        val lock=step*drop
        val base=mix(chest-V.UP*(1.04f*size),origin-V.UP*(1.04f*k),lock)
        altar.amount=rise*drop
        altar.roof=base+offset(0f,1.48f*altar.amount,-1.82f*lock)+SurgePose.stageShift(s,turn,size)
        val hit=s.finaleAge-RiftTiming.STRIKE
        // The final dodge may leave the player off axis. Re-aim during the
        // wind-up, then keep the cut in world space even if the head moves.
        // dot(roof-eye, rotatedRight) = tan(tilt) * (roof.y-eye.y)
        // puts the roof seam and the launch eye on one inclined plane.
        if(s.settling && (hinge==null || s.finaleAge<RiftTiming.CHARGE)){
            hinge=eye
            val d=altar.roof-eye
            val side=V.dot(d,rot.rotateVector(V(1f,0f,0f)))
            val away=-V.dot(d,front)
            val correction=tan(bladeTilt)*d.y/max(.1f,hypot(side,away))
            cutYaw=atan2(-side,away)+asin(correction.coerceIn(-1f,1f))
        }
        // Both outcomes tear through the shell. A failed defence lingers on
        // the fracture longer, then both leave a clear view until recovery.
        altar.opening=ease(hit,.085f,if(s.failed).88f else .69f)
        val leap=ease(hit,.085f,.46f)*drop
        altar.feet=altar.roof+offset(-1.08f*leap,.24f*leap,.10f*leap)
        altar.size=size+(k-size)*lock
        // Both rotations are yaw-only. Take the shortest path home.
        val axis=turn.rotateVector(V(0f,0f,1f))
        val angle=atan2(front.x*axis.z-front.z*axis.x,V.dot(front,axis))
        val face=if(s.settling)cutYaw*ease(s.finaleAge,0f,RiftTiming.CHARGE) else 0f
        altar.rotation=turn*yaw((angle+face)*lock)
        return altar
    }

    private fun rift(s:BossSurge,l:V,r:V,stage:Boolean){
        val t=s.age
        val foot=altar.roof
        val end=s.finaleAge
        val hands=(l+r)*.5f
        val open=1f-ease(s.outro,.12f,.94f)
        val cutTime=end-RiftTiming.STRIKE
        val flash=cutTime in -.067f.. .085f
        if(altar.opening>0f)sever(s,stage)
        if(stage){
            if(altar.opening==0f)put("surge_night",slots[0],aim-front*.44f,rot,V.ONE)
            if(flash)put("surge_ink",slots[0],aim-front*.40f,rot,V.ONE)
            val gates=ease(t,5.39f,5.95f)*(1f-ease(t,8.68f,10.39f))
            if(gates>.006f){
                val spread=(.38f+2.3f*ease(t,5.54f,7.89f))*k
                put("surge_gates",slots[0],foot+offset(0f,.48f,-1.71f),rot,
                    V(spread,4.1f*gates*k,k))
            }
        }
        // First the shadows swallow the red sky. The shrine then unfolds
        // in monochrome and returns to colour as the second seal locks.
        val shadow=1f-ease(t,.55f,2.85f)
        val blood=ease(t,9.62f,10.85f)
        val vortex=(shadow+blood*(1f-ease(end,.1f,1.35f)))*open
        if(vortex>.006f){
            val w=k*vortex
            put("surge_storm",slots[0],foot+offset(0f,.48f,-1.56f),rot*roll(-t*.134f),V(w,w,w))
        }
        val spread=ease(t,RiftTiming.RISE,8.53f)*(1f-ease(s.outro,.43f,1f))
        if(spread>.003f && altar.opening==0f){
            val w=altar.size*spread
            val dims=V(w,altar.size*(.26f*spread+.74f*altar.amount),w)
            put(if(t<10.38f)"surge_pale" else "surge_altar",slots[0],foot,altar.rotation,dims)
        }
        if(crossed(s,6.94f) || crossed(s,8.12f) || crossed(s,RiftTiming.ALTAR_READY)){
            for(side in -1..1 step 2)burst(foot+offset(side*.69f*open,-.04f,.26f),
                offset(side*.54f,.96f,.35f),Burst.LAND,if(t<10f)Tint.PEARL else Tint.RED)
        }
        val flare=ease(t,1.03f,1.64f)*(1f-ease(t,2.69f,3.56f))+
            ease(t,4.92f,5.56f)*(1f-ease(t,6.86f,7.26f))
        if(flare>.006f){
            val light=.42f*flare
            cut(0,hands+offset(0f,.146f,.009f),.019f,light*2.1f,light*.41f)
            if(crossed(s,5.50f))burst(hands,V.UP,Burst.CHARGE,Tint.RED)
        }
        val smoke=(shadow+ease(t,9.18f,10.55f))*(1f-ease(end,.07f,1.27f))
        if(smoke>.004f){
            val width=k*smoke
            put("surge_ash",slots[0],foot+offset(0f,.96f,.43f),rot*roll(t*.47f),
                V(1.8f*width,1.47f*width,.78f*width))
        }
        if(blood>.006f && !flash && altar.opening<=0f){
            val width=k*blood*open
            val rune=1.18f*width*(1f-ease(end,.32f,1.52f))
            if(rune>.004f)put("surge_seal",slots[0],foot+offset(0f,.86f,-.47f),rot*roll(t*.43f),V(rune,rune,rune))
            if(width>.004f)put("surge_seal",slots[1],foot+offset(0f,.019f,0f),
                rot*pitch(-1.571f)*roll(-t*.57f),V(width,width,width))
        }
        if(t<RiftTiming.FIRST_CUT)return
        if(end<.21f)storm(s,hands)
        if(s.resolved>responses){
            val side=s.dodgeAt(s.resolved-1)
            burst(aim+offset(-side*.25f,-.10f,-.62f),offset(side.toFloat(),.35f,-.4f),
                if(s.lastSuccess)Burst.DEFLECT else Burst.POWER,if(s.lastSuccess)Tint.AQUA else Tint.RED)
        }
        if(s.splitting)cleave(s,hands,foot,stage)
    }

    // One hinge drives all three depths. The emissive rim follows the shell
    // surface; the shrine carries a baked bevel on its actual triangle edges.
    // Once the edges reach the periphery the pool retires every half. Never
    // draw the uncut black shell again on the way back down to the mat.
    private fun sever(s:BossSurge,stage:Boolean){
        if(altar.opening>=1f)return
        val center=hinge ?: return
        val roof=altar.roof-center
        val axis=altar.rotation
        val local=V(V.dot(roof,axis.rotateVector(V(1f,0f,0f))),roof.y,
            V.dot(roof,axis.rotateVector(V(0f,0f,1f))))
        val tilt=roll(-bladeTilt)
        val undo=roll(bladeTilt)
        for(side in -1..1 step 2){
            val edge=axis*tilt*yaw(-side*1.48f*altar.opening)
            val frame=edge*undo
            val sky=center+frame.rotateVector(V(0f,0f,-.44f))
            if(stage)put(if(side<0)"surge_night_l" else "surge_night_r",slots[0],sky,frame,V.ONE)
            put(if(side<0)"surge_sever_l" else "surge_sever_r",slots[0],sky,edge,V.ONE)
            val landing=center+frame.rotateVector(local)
            put(if(side<0)"surge_altar_l" else "surge_altar_r",slots[0],landing,frame,V.ONE*altar.size)
            if(s.failed && crossed(s,s.windup+s.span+RiftTiming.STRIKE+.24f))
                burst(landing,edge.rotateVector(V(side*.63f,-side*.51f,.1f)),Burst.SHATTER,Tint.RED)
        }
    }

    // A single collapse and a hollow expanding shell, leaving the portrait
    // clear. The authored shell has no filled surface across the eyes.
    private fun rupture(s:BossSurge,p:V){
        val u=s.finaleAge-SurgeFinish.BURST
        if(u<0f)return
        val purple=s.kind==TrailBoss.ORBIT
        if(crossed(s,s.windup+s.span+SurgeFinish.BURST)){
            for(side in -1..1 step 2){
                val dir=offset(side*.85f,if(purple).5f else side*.55f,-.2f)
                burst(p,dir,Burst.SHATTER,if(purple || side>0)Tint.VIOLET else Tint.AQUA)
            }
            burst(p,V.UP,Burst.POWER,Tint.PEARL)
        }
        if(u>=.86f)return
        val sweep=1f-(1f-u/.86f)*(1f-u/.86f)
        val spin=(if(purple)1f else -1f)*(.08f+.43f*sweep)
        val mesh=if(purple)"surge_implosion" else "surge_overload"
        // Flatten the white core to a line. Only the hollow outer wave
        // carries past the eyes, revealing the caster through the centre.
        val flat=1f-ease(u,.193f,.432f)
        if(flat>.003f){
            val r=(.21f+1.07f*ease(u,0f,.241f))*k
            put(mesh,slots[0],safe(p,r*.15f),rot*roll(spin*flat),V(r,r*flat,r*flat))
        }
        if(u>.093f){
            val remnants=if(purple)"surge_orbit_embers" else "surge_echo_embers"
            disc(remnants,0,p+offset(0f,0f,.19f*sweep),.08f+1.90f*sweep,-spin)
        }
        if(u<.41f)halo(2,p,.13f+4.1f*u,spin*2f,.12f)
    }

    // Two depths of slashes: lingering cuts behind the seal and much faster
    // ink blades that fly past the player. Only the ten arrows are scored.
    private fun storm(s:BossSurge,hands:V){
        val elapsed=s.age-RiftTiming.FIRST_CUT
        val latest=floor(elapsed/RiftTiming.CUT_STEP).toInt()
        val source=hands+offset(0f,.05f,.084f)
        for(n in max(0,latest-5)..latest){
            val start=RiftTiming.FIRST_CUT+n*RiftTiming.CUT_STEP
            if(start>=s.windup+s.span)continue
            val age=s.age-start
            val sign=if(n%2==0)-1f else 1f
            val a=sign*(cuts[(n*5+n/4)%cuts.size]+.35f*sin(n*1.78f))
            if(crossed(s,start) && n%6==0)burst(source,offset(-sign,-.4f,.76f),Burst.SWEEP,Tint.RED)
            if(age in 0f.. .40f && s.finaleAge<.09f){
                val trace=ease(age,0f,.038f)*(1f-ease(age,.14f,.40f))
                val p=altar.feet+offset(sign*(.74f+.58f*sin(n*2.21f)),1.24f+.67f*cos(n*1.49f),-.53f)
                if(trace>.02f)put("surge_streaks",slots[4+n%6],p,rot*roll(-a+.64f),V(3.53f,1.96f*trace,1f)*k)
            }
            if(age<=0f || age>=.211f)continue
            val run=ease(age,0f,.145f)
            val edge=ease(age,0f,.033f)*(1f-ease(age,.14f,.211f))
            if(edge<.012f)continue
            val lane=sign*(.27f+.16f*cos(n*1.13f))
            val target=aim+offset(-sin(a)*lane,.141f+cos(a)*lane,-.608f)
            val p=mix(source,target,run)+offset(sign*.113f,0f,0f)
            val length=.51f+2.77f*run
            put("surge_streaks",slots[n%4],safe(p,.111f*k),rot*roll(a+.064f*(1f-run)),
                V(length,edge*(if(n%4==0)1.48f else .95f),.81f)*k)
            if(n%3==0)cut(0,p+offset(0f,.064f*sign,-.015f),a-.12f*sign,length*.94f,edge*.33f)
        }
    }

    private fun cleave(s:BossSurge,hands:V,foot:V,stage:Boolean){
        val u=s.finaleAge
        val at=s.windup+s.span
        val fire=u-RiftTiming.CHARGE
        val hit=u-RiftTiming.STRIKE
        val draw=ease(u,.09f,1.30f)
        val axis=altar.rotation
        val bladeAxis=axis*roll(-bladeTilt)
        val focus=foot+bladeAxis.rotateVector(V(0f,1.12f,.59f)*k)
        if(fire<0f){
            val life=ease(u,.04f,.37f)*(1f-ease(u,1.31f,1.51f))
            if(life>.006f){
                val radius=(1.79f-.99f*draw)*life
                disc("surge_gather",0,focus,radius,-u*(.71f+draw))
                disc("surge_gather",1,focus+offset(0f,.02f,.12f),radius*.63f,1.84f*u)
            }
            cut(0,focus,1.5708f,2.97f*draw,.17f+.12f*draw,bladeAxis)
            cut(1,focus,0f,1.38f*life,.22f*life)
            if(crossed(s,at+.54f))burst(hands,V.UP,Burst.CHARGE,Tint.RED)
            return
        }
        val path=ease(fire,0f,RiftTiming.STRIKE-RiftTiming.CHARGE)
        val blade=1f-ease(hit,.055f,.193f)
        val target=safe((hinge?:aim)+axis.rotateVector(V(0f,0f,-.694f)*k),.17f*k)
        val p=mix(focus,target,path)
        if(crossed(s,at+RiftTiming.CHARGE))burst(focus,target-focus,Burst.LAUNCH,Tint.PEARL)
        if(blade>.004f){
            val size=(.046f+.31f*ease(fire,0f,.38f))*blade
            put("surge_cleave",slots[0],p,bladeAxis,V(size,2.57f+1.08f*path,.41f)*k)
            disc("surge_gather",0,p,(.75f+.69f*path)*blade,.17f-fire*.24f)
        }
        if(crossed(s,at+RiftTiming.STRIKE)){
            for(side in -1..1 step 2)burst(target,offset(side.toFloat(),.28f,-.31f),Burst.SHATTER,Tint.PEARL)
        }
        val dissipate=1f-ease(hit,.052f,.18f)
        if(hit>=0f)cut(0,target,1.5708f,3.02f*dissipate,.39f*dissipate,bladeAxis)
        if(!stage || dissipate<.005f || fire<.01f)return
        val floor=foot-V.UP*(1.47f*k)
        val toward=axis.rotateVector(V(0f,0f,1f))
        val reach=max(.02f,V.dot(target-floor,toward)+.16f*k)*path
        val start=safe(floor+toward*reach)
        val spread=ease(fire,0f,.39f)*dissipate
        if(spread<.002f)return
        put("surge_fault",slots[0],start,axis,V(2.03f*k*spread,k,reach+.81f*k))
        val spray=ease(fire,.05f,.47f)
        if(spray>.003f){
            val h=sin(PI.toFloat()*ease(fire,.07f,1.24f))
            put("surge_rubble",slots[0],start+V.UP*(.67f*k*h),axis,
                V((.85f+1.43f*spray)*k*dissipate,(.04f+1.93f*h)*k*dissipate,reach+.71f*k))
        }
    }

    private fun disc(mesh:String,i:Int,p:V,r:Float,spin:Float=0f,tilt:Float=0f){
        if(r<.005f)return
        val a=r*k
        put(mesh,slots[i],safe(p,a*(.15f+abs(sin(tilt)))),rot*roll(spin)*pitch(tilt),V(a,a,a))
    }

    private fun nova(i:Int,p:V,r:Float,spin:Float){
        if(r<.005f)return
        val a=r*k
        put("surge_nova",slots[i],safe(p,.38f*a),rot*roll(spin),V(a,a,a))
    }

    /** The two currents peel away from the palms, hold either side of
     * the seal, then meet on a tilted axis. Their contact plane deforms
     * before the violet core swallows both colours. */
    private fun converge(s:BossSurge,l:V,r:V,meet:V,shift:V){
        val t=s.age
        val u=t-OrbitTiming.MERGE
        if(t<OrbitTiming.AZURE || u>1.94f)return
        val bank=ease(u,-1.32f,-.49f)*(1f-ease(u,-.37f,.26f))
        val axis=.73f*bank
        val close=ease(u,-.76f,.026f)
        val crush=ease(u,-.048f,.17f)*(1f-ease(u,.21f,.56f))
        val sink=ease(u,.30f,.99f)
        val apart=(.90f+.094f*bank-.63f*close-.104f*crush)*(1f-sink)
        val center=mix(point(0f,.235f+.034f*sin(3.1f*t),.42f)+shift,meet,ease(u,-.94f,-.04f))
        val arm=offset(apart*cos(axis),apart*sin(axis),.104f*bank)
        fun current(blue:Boolean,hand:V){
            val start=if(blue)OrbitTiming.AZURE else OrbitTiming.SCARLET
            val side=if(blue)1f else -1f
            val age=t-start
            val form=ease(age,0f,.56f)*(1f-sink)
            if(form<.005f)return
            val drift=hand+offset(.079f*side,.129f,.049f)
            val pos=mix(drift,center+arm*side,ease(age,.07f,1.05f))
            val grow=ease(age,.028f,1.24f)
            val breath=1f+.034f*sin(5.75f*t+side)
            val outer=(.143f+.377f*grow-.159f*close+.071f*crush)*form*breath
            val size=outer*k
            val p=safe(pos,size*1.14f)
            val spin=age*(if(blue)-1.31f else 1.59f)
            val shape=V(1f-.43f*crush,1f+.26f*crush,1f+.19f*crush)*size
            put(if(blue)"surge_azure" else "surge_scarlet",slots[0],p,
                rot*roll(spin*(1f-.86f*crush)+axis)*pitch(.264f*sin(age*2.7f)),shape)
            val glow=outer*2.48f*(1f-ease(u,-.24f,.10f))
            disc(if(blue)"surge_tide" else "surge_flame",0,p,glow,
                axis+.073f*sin(3.74f*t+side),.124f*sin(age*3.21f))
            val knot=1f-ease(age,.024f,.67f)
            ball(if(blue)"surge_blue" else "surge_red",0,p,outer*knot,spin)
            if(crossed(s,start+.19f))burst(p,V.UP,Burst.CHARGE,if(blue)Tint.AQUA else Tint.RED)
            if(age>.84f && u<-.18f && periodic(s,.86f) && (t/.86f).toInt()%2==if(blue)0 else 1)
                burst(p+offset(0f,outer*.52f,outer*.61f),center-p,Burst.CHARGE,if(blue)Tint.AQUA else Tint.RED)
        }
        current(true,r)
        current(false,l)
        if(u<-.12f)return
        // Flatten the contact sheet, throw droplets out past the two cores
        // and pull the spinning purple knot into the extended fingertips.
        val rim=ease(u,-.09f,.21f)*(1f-ease(u,.45f,.99f))
        if(rim>.005f){
            val span=(1.04f+.32f*ease(u,.14f,.79f))*k*rim
            put("surge_splash",slots[0],safe(meet,.45f*span),
                rot*roll(axis)*pitch(.62f*u),V(span*(.84f+.38f*u),span,span))
        }
        val flash=ease(u,-.086f,.07f)*(1f-ease(u,.12f,.38f))
        disc("surge_lens",1,meet+offset(0f,0f,.17f),.81f*flash)
        val swirl=ease(u,-.10f,.37f)*(1f-ease(u,.85f,1.71f))
        val radius=(.765f+.035f*sin(23f*u))*swirl
        disc("surge_junction",0,meet+offset(0f,0f,.17f*swirl),radius,2.91f*u)
    }

    private fun orbit(s:BossSurge,l:V,r:V,shift:V,finger:V?,stage:Boolean){
        val t=s.age
        val fuse=t-OrbitTiming.MERGE
        val trigger=t-OrbitTiming.FIRE
        if(stage){
            put("surge_void",slots[0],point(0f,.19f,-.62f),rot,V.ONE)
            if(OrbitTiming.ink(t))put("surge_ink",slots[0],aim+rot.rotateVector(V(0f,0f,-.37f)),rot,V.ONE)
            else put("surge_glacier",slots[0],point(0f,-1.046f,-.62f),rot,V(k,k,k))
        }
        val low=ease(t,6.32f,OrbitTiming.MERGE)
        val meet=point(0f,.186f-.205f*low,.621f)+shift
        converge(s,l,r,meet,shift)
        if(fuse<-.21f)return
        val toTip=ease(t,8.66f,9.55f)
        val pinch=finger?:l+offset(.018f,.102f,.052f)
        val centre=mix(meet,pinch,toTip)
        val prime=ease(fuse,-.033f,.28f)
        // Pull the corona into a point before the fingers open, so the
        // silhouette stays readable at battle distance through the flick.
        val ignition=prime*(1f-ease(t,11.67f,12.03f))
        val glint=ease(t,9.15f,9.61f)*ignition
        val blink=.5f+.5f*cos(11.9f*t)
        if(crossed(s,OrbitTiming.MERGE))burst(meet,V.UP,Burst.BREAK,Tint.VIOLET)
        if(ignition>.002f){
            val core=(.142f-.111f*toTip+.008f*blink)*ignition
            ball("surge_purple",0,centre,core,-t*4.3f)
            disc("surge_arcs",0,centre,(.352f-.265f*toTip)*ignition,t*.93f)
            halo(0,centre,1.58f*core,t*.56f,.28f*sin(5f*t))
            disc("surge_lens",0,centre,glint*(.414f+.128f*blink),.041f*sin(t*3.98f))
            for(i in 0..1){
                val u=(max(t-9.08f,0f)/1.14f+.5f*i)%1f
                val width=(.163f+1.04f*u)*glint
                disc("surge_iris",i,centre,width,t*(if(i==0).43f else -.29f),.077f*sin(t))
            }
            if(fuse>0f && periodic(s,.75f))burst(centre,V.UP,Burst.CHARGE,Tint.VIOLET)
        }
        if(t>=12.03f && trigger<0f){
            ball("surge_purple",0,centre,.017f+.004f*blink,-t*5f)
            disc("surge_lens",0,centre,.073f+.012f*blink)
        }
        if(trigger<0f)return

        // One projectile travels from the flick into the near field. Lock its
        // launch point, so recoil cannot pull it back towards the caster.
        if(muzzle==null || lastAge<OrbitTiming.FIRE)muzzle=centre
        val source=muzzle?:centre
        val ward=safe(aim+offset(0f,-.182f,-.805f),.35f*k)
        if(crossed(s,OrbitTiming.FIRE))burst(source,ward-source,Burst.LAUNCH,Tint.VIOLET)
        if(trigger<.66f){
            val flash=1f-ease(trigger,.048f,.43f)
            val open=.091f+.909f*ease(trigger,0f,.165f)
            nova(0,source,.622f*flash*open,.41f)
            disc("surge_lens",0,source,.981f*flash*open)
            disc("surge_iris",0,source,(.22f+.67f*ease(trigger,0f,.44f))*flash,t*.42f)
        }
        if(s.releaseAge<0f){
            val u=trigger/(OrbitTiming.IMPACT-OrbitTiming.FIRE)
            val orb=mix(source,ward,u*(.56f+.44f*u))
            val radius=.024f+.235f*ease(u,0f,.52f)
            ball("surge_purple",0,orb,radius,8.1f*t)
            disc("surge_arcs",0,orb,radius*1.7f,-t*2.3f)
            disc("surge_iris",1,orb,radius*1.43f,t*3.3f)
            if(periodic(s,.18f))burst(orb,source-ward,Burst.CHARGE,Tint.VIOLET)
            return
        }
        // Keep the projectile's transform, spin and instance through every
        // guard. Only a crescent of the pressure front reaches each hand.
        val arrival=1f-ease(s.releaseAge,.032f,.46f)
        if(crossed(s,s.windup))burst(ward,V.UP,Burst.POWER,Tint.VIOLET)
        if(s.failed && s.finaleAge>=SurgeFinish.BURST){
            rupture(s,ward)
            return
        }
        val fade=if(s.failed)(1f+.29f*ease(s.finaleAge,0f,.23f))*
            (1f-ease(s.finaleAge,.24f,SurgeFinish.BURST)) else 1f-ease(s.outro,.10f,.84f)
        val pulse=sin(PI.toFloat()*s.beatProgress)
        val recoil=if(s.resolved>0)1f-ease(s.answerAge,.012f,.28f) else 0f
        val radius=(.259f-.047f*pulse+.019f*recoil)*fade
        ball("surge_purple",0,ward,radius,8.1f*t)
        disc("surge_arcs",0,ward,radius*1.7f,-t*2.3f)
        disc("surge_iris",1,ward,radius*(1.43f+.48f*pulse),t*3.3f,.32f*sin(5f*s.releaseAge))
        halo(1,ward,(.29f+.047f*pulse)*fade,2.75f*t,.67f*cos(3.8f*t))
        nova(0,ward,.43f*arrival,.216f)
        fun target(side:Int)=ward+offset(.307f*side,if(side==0)-.19f else -.038f,.021f)
        if(!s.settling){
            val u=s.beatProgress
            val next=target(s.guardSide)
            val p=mix(ward,next,.56f*ease(u,0f,.96f))
            val wave=(.214f+.32f*u)*ease(u,0f,.21f)*(1f-ease(u,.91f,1f))
            halo(0,p,wave,t*2.21f,-.28f*s.guardSide)
            if(crossed(s,s.windup+s.index*s.interval+.31f))
                burst(ward,next-ward,Burst.CHARGE,Tint.VIOLET)
        }
        if(s.resolved==0 || s.answerAge>.65f)return
        val side=s.guardAt(s.resolved-1)
        val at=target(side)
        val u=s.answerAge/.65f
        val out=1f-ease(u,.12f,.98f)
        val push=if(s.lastSuccess)1f else -.28f
        val p=at+offset(.078f*side*u,.116f*u,-.384f*push*u)
        val yaw=2.398f*s.resolved
        disc("surge_lens",0,p,.24f*(1f-ease(u,.01f,.27f)),yaw)
        disc("surge_iris",0,ward,(.31f+.52f*sqrt(u))*out,yaw)
        if(s.lastSuccess)halo(2,ward,(.30f+.34f*u)*out,yaw,.18f)
        if(s.resolved>responses)burst(at,front*(-push),
            if(s.lastSuccess)Burst.DEFLECT else Burst.SHATTER,if(s.lastSuccess)Tint.AQUA else Tint.VIOLET)
    }

    private fun bloom(i:Int,p:V,r:Float,spin:Float){
        if(r<.008f)return
        val radius=k*r
        put("surge_bloom",slots[i],safe(p,.09f*radius),rot*roll(spin),V(radius,radius,radius))
    }

    private fun collision(mesh:String,p:V,r:Float,spin:Float,tilt:Float){
        // Bound depth without detaching the thin disc from the beam ends.
        // The nearest shard is within .27 local metres of the contact plane.
        val radius=min(r*k,(nearest-V.dot(p,front))/(.27f+abs(sin(tilt))))
        if(radius<.003f)return
        put(mesh,slots[0],p,rot*roll(spin)*pitch(tilt),V(radius,radius,radius))
    }

    private fun echo(s:BossSurge,partner:V?,finger:V?,stage:Boolean){
        val t=s.age
        val fire=s.releaseAge
        val load=ease(t,1.65f,2.22f)
        val aimWeight=ease(t,2.24f,EchoTiming.FIRE)
        val squeeze=ease(t,2.08f,2.48f)*(1f-ease(fire,-.035f,.08f))
        val blast=ease(fire,-.034f,.064f)*(1f-ease(fire,.067f,.36f))
        val pulse=max(1f-ease(s.answerAge,0f,.23f),.54f*(1f-ease(s.echoImpactAge,0f,.095f)))
        val fade=if(s.failed)1f-ease(s.finaleAge,.375f,SurgeFinish.BURST) else 1f-ease(s.outro,.085f,.65f)
        if(stage){
            // Closed, world-locked sky and an opaque floor under both actors.
            // Only the loose fragments drift. Keep the horizon stationary.
            val floor=point(0f,-1.046f,-.62f)
            val scale=V(k,k,k)
            put("surge_abyss",slots[0],point(0f,.19f,-.62f),rot,V(1f,1f,1f))
            put("surge_deck",slots[0],floor,rot,scale)
            put("surge_debris",slots[0],floor+V.UP*((.077f*sin(t*1.71f)+.087f*blast)*k),
                rot*yaw(.159f*sin(.43f*t)),scale)
        }

        val impact=aim+offset(0f,-.16f,-.84f)
        if(s.failed && s.finaleAge>=SurgeFinish.BURST){
            rupture(s,impact)
            return
        }
        val kindle=ease(t,.16f,.47f)
        val swell=ease(t,1.63f,2.018f)*(1f-ease(t,2.042f,2.39f))
        val speed=t*3f+load*2.4f+squeeze*1.12f
        val tip=finger?:point(-.29f,.117f,.45f+.23f*aimWeight)+SurgePose.stageShift(s,rot,k)
        // The raised spark rolls over the finger and seats exactly on the
        // animated pad at launch. Neither palm is a secondary emitter.
        val from=safe(tip+offset(0f,(.084f+.009f*sin(7f*t)+.049f*swell)*(1f-aimWeight),
            .051f*sin(3.14159f*aimWeight)),(.112f+.14f*swell)*k)
        val feed=ease(t,1.48f,1.96f)*(1f-ease(fire,-.018f,.32f))
        if(partner!=null && feed>.01f){
            ball("surge_seed",0,partner,.08f*feed,speed)
            for(i in 0..2){
                val u=(t*1.53f+i/3f)%1f
                val arc=sin(3.14159f*u)
                val p=mix(partner,from,u)+offset(.05f*arc,.225f*arc,-.09f*arc)
                ball("surge_seed",i+5,p,.038f*arc*feed,speed+u)
            }
        }
        val size=.074f+.007f*sin(t*8f)*(1f-load)+.081f*load+.087f*swell-.098f*squeeze+
            .087f*blast-.049f*ease(fire,.09f,.4f)
        ball("surge_seed",3,from,size*kindle*fade,-speed*1.8f)
        halo(0,from,(.117f+.125f*load+.101f*swell-.17f*squeeze-.122f*ease(fire,.09f,.40f))*kindle*fade,
            speed,.49f*sin(t*3f))
        if(fire<0f){
            halo(1,from,(.326f-.231f*squeeze)*load,-speed*.58f,.98f)
            bloom(0,from,(.142f+.032f*sin(5.71f*t)+.094f*load+.195f*swell)*kindle*(1f-squeeze),-.87f*t)
            if(t in .4f..1.67f && periodic(s,.19f)){
                burst(from,offset(cos(7f*t),.82f,sin(7f*t)),Burst.CHARGE,Tint.VIOLET)
            }else if(t>1.67f && s.charge<.98f && periodic(s,.21f) && partner!=null){
                burst(partner,from-partner,Burst.CHARGE,Tint.VIOLET)
            }
            return
        }
        val end=safe(aim+offset(-.446f,-.493f,-.72f),.32f*k)
        if(crossed(s,s.windup)){
            burst(from,end-from,Burst.LAUNCH,Tint.VIOLET)
            burst(from,front*(-1f),Burst.SHATTER,Tint.VIOLET)
        }
        // Hold the contact fraction between punches. The actors recoil but
        // neither elapsed time nor music can buy progress for the player.
        val entering=if(s.successes>0)1f else ease(fire,0f,.19f)
        val hits=s.successes-(if(s.lastSuccess)1f-ease(s.answerAge,0f,.115f) else 0f)
        val back=(hits/s.beats).coerceIn(0f,1f)
        val drive=1f-s.shareAt(hits)
        val overrun=if(s.failed)ease(s.finaleAge,0f,.44f) else 0f
        val clash=mix(mix(from,end,entering*drive),impact,overrun)
        val period=EchoTiming.BEAT
        val phase=fire-period
        val accent=ease(phase,-.11f,0f)*(1f-ease(phase,0f,.28f))
        val beat=.5f+.5f*cos(6.283185f*fire/period)
        val force=max(accent,max(pulse,.29f*beat))
        beam(3,from,clash,(.251f+.067f*blast+.029f*beat-.054f*back+.034f*accent)*fade,
            -4.1f*t,fire/period)
        val counter=if(s.successes>0)1f-overrun else ease(fire,.15f,.23f)*(1f-overrun)
        if(counter>0f){
            beam(4,end,clash,(.177f+.068f*back+.047f*force+.023f*accent)*fade*counter,
                4.6f*t,fire/period+.41f,true)
        }
        ball("surge_seed",4,clash,(.132f+.054f*force+.034f*blast)*fade,-t*6.1f)
        bloom(0,from,(.213f+.181f*blast+.039f*beat)*fade,t*1.8f)
        val live=counter
        if(live>.001f){
            val width=(.309f+.118f*force+.058f*accent)*live*fade
            collision("surge_clash",clash,width,.28f+.23f*sin(6.3f*t),.33f*sin(4.2f*t))
            val fragments=(.405f+.181f*force+.083f*accent)*live*fade
            collision("surge_shards",clash,fragments,-1.8f*t,.23f)
        }
        if(crossed(s,s.windup+period))burst(clash,V.UP,Burst.SHATTER,Tint.PEARL)
        val rupture=ease(s.outro,.015f,.29f)*(1f-ease(s.outro,.39f,.92f))
        val flare=max(.56f*accent,max(.445f*pulse,.91f*rupture))
        if(flare>.004f){
            collision("surge_rupture",clash,flare,.07f*sin(t*8f)-.24f*rupture,.085f*sin(t*9f))
            if(rupture>.02f)halo(6,clash,.82f*rupture,2.4f*rupture,.18f)
        }
        if(s.settling){
            val u=ease(s.outro,.06f,.83f)
            halo(2,mix(clash,if(s.passed)end else from,u*.48f),.42f*sin(u*3.14159f),t*3f,.44f)
        }else if(s.lastSuccess && s.answerAge<.25f)
            halo(2,clash,.39f*sin(3.14159f*s.answerAge/.25f),t*4f,.43f)
        if(s.resolved>responses){
            burst(clash,if(s.lastSuccess)front*(-1f) else V.UP,
                if(s.settling)Burst.BREAK else Burst.POWER,if(s.lastSuccess)Tint.AQUA else Tint.VIOLET)
        }else if(!s.settling && fire>.20f && periodic(s,.24f) && s.answerAge>.19f)
            burst(clash,V.UP,Burst.CHARGE,Tint.VIOLET)
    }
}
