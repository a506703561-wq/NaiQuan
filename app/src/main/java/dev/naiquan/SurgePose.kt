package dev.naiquan

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3 as V
import kotlin.math.*

/**
 * Articulated casts for the three expedition rigs. All envelopes are sampled
 * from the battle clock. Crossing a beat or resuming cannot replay a wind-up.
 * Distances use the unscaled puppet, where +Z points towards the player.
 */
internal class SurgePose {
    class Hand(val side: Float) {
        var wrist = V.ZERO
            private set
        var elbow = V.ZERO
            private set
        var yaw = 0f
        var pitch = 0f
        var bank = 0f

        private val shoulder = V(side * .271f, 1f, 0f)
        private val pole = V(side * .82f, -1f, -.35f)
        private val sealPole = V(side, -.25f, -.22f)

        /** Match the relaxed joints baked in tools/orbit_fall.py before
         * the victory shot switches from the live rig to the falling torso. */
        fun relax(){
            elbow=if(side<0f)V(-.530f,.896f,-.161f) else V(.535f,.860f,-.161f)
            wrist=if(side<0f)V(-.810f,.994f,-.214f) else V(.822f,.784f,-.214f)
            yaw=0f
            pitch=0f
            bank=if(side<0f)1.24f else -1.86f
        }

        /** Bend the elbow out and down, allowing the plush limbs to stretch
         * slightly at full extension. Keep the bend continuous at lockout. */
        fun reach(x: Float, y: Float, z: Float, elbowsOut: Boolean = false) {
            wrist = V(side*x, y, z)
            val delta = wrist - shoulder
            val axis = delta / delta.length().coerceAtLeast(.001f)
            val guide = if (elbowsOut) sealPole else pole
            val bend = guide - axis * V.dot(axis, guide)
            val arc = sqrt((.325f*.325f - .25f*V.dot(delta,delta)).coerceAtLeast(.0025f))
            elbow = shoulder + delta*.5f + bend*(arc/bend.length().coerceAtLeast(.001f))
        }
    }

    val left = Hand(-1f)
    val right = Hand(1f)

    fun sample(a: FrogActing, s: BossSurge) {
        if(s.retreating){
            SurgeRetreat.pose(s,a,this)
            return
        }
        val release = when {
            s.done -> 1f
            s.kind == TrailBoss.ORBIT -> 0f
            else -> ease(s.outro,.36f,1f)
        }
        val w = ease(s.age,0f,.32f) * (1f - release)
        a.pose = FrogActing.Hands.SURGE
        a.weight = w
        a.beat = s.beatProgress
        val surge = s.charge
        val end = bump(s.outro, 0f, .26f, .94f)
        val repel = if (s.passed) end else 0f
        val impact = bump(s.releaseAge, -.12f, .084f, .38f)
        a.startle = w*repel
        a.focus = w*(.45f + .48f*surge)*(1f-repel)
        when (s.kind) {
            TrailBoss.RIFT -> {
                // Form the invocation in darkness, open the arms as the
                // shrine rises, then lock the seal above its roof.
                val t = s.age
                val prayer=ease(t,.21f,1.42f)*(1f-ease(t,6.86f,8.16f))
                val rise = ease(t,6.8f,RiftTiming.ALTAR_READY)
                val closeAt = RiftTiming.SEAL_READY-.17f
                val join = ease(t,RiftTiming.ALTAR_READY,closeAt)
                val turn = ease(t,RiftTiming.ALTAR_READY,closeAt-.06f)
                val lock = ease(t,closeAt,RiftTiming.SEAL_READY)
                val final=s.finaleAge
                val draw=ease(final,.09f,1.28f)
                val snapDown=ease(final,1.42f,1.69f)
                val cock=draw-snapDown
                val follow=snapDown*(1f-ease(final,2.26f,2.83f))
                val loose = ease(s.outro,.03f,.43f)
                val breath = sin(2.7f*(t-RiftTiming.SEAL_READY))*lock
                val snap = bump(t,closeAt-.04f,closeAt+.065f,RiftTiming.SEAL_READY)
                val bow = w*(.18f*rise + .036f*snap - .125f*repel+.076f*prayer-.21f*cock+.143f*follow)
                a.yaw=w*(-.27f*cock+.205f*follow)
                a.pitch = bow
                // The rig pitches around the waist. Counter the resulting
                // toe dip locally. The stage alone supplies the altar height.
                a.lift = .146f*bow
                a.press = w*(.027f*bump(t,0f,.31f,.73f) + .013f*snap + .021f*end)
                a.squint = w*(.22f*rise - .14f*lock + .28f*snap)
                a.crook = w*.29f*lock*(1f-loose)
                val speaking=t in RiftTiming.INVOKE..3.04f || t in RiftTiming.NAME..6.91f
                a.jaw = w*(.08f+.13f*lock+if(speaking).25f+.13f*sin(16f*t) else .19f*follow)
                a.focus = w*(.49f+.49f*rise)*(1f-repel)
                fun seal(h: Hand) {
                    // Mirrored PalmR/L mesh tips reach 89.55 mm inwards at
                    // this angle. Keep the wrists apart and the eyes clear.
                    val lead=h===left
                    h.reach(.408f+.31f*rise-.628f*join+.31f*loose-.318f*prayer+
                        (if(lead).27f*cock+.043f*follow else .531f*cock+.47f*follow),
                        .938f+.237f*rise-.174f*join-.007f*lock+.007f*breath-.172f*loose+.056f*prayer+
                            (if(lead).54f*cock-.165f*follow else -.22f*cock-.30f*follow),
                        .403f-.209f*rise+.251f*join-.007f*lock+.005f*breath-.071f*loose+.035f*prayer+
                            (if(lead)-.27f*cock+.259f*follow else -.26f*cock-.46f*follow),
                        elbowsOut=true)
                    h.yaw = h.side*(-.37f+.49f*rise-1.595f*turn+.96f*loose-1.105f*prayer+.4f*cock+.34f*follow)
                    h.pitch = .09f-.17f*rise+.54f*turn-.36f*loose+.37f*prayer-.65f*cock+1.04f*follow
                    h.bank = h.side*(-.24f-.51f*rise+.78f*turn-.53f*loose+.27f*prayer-.45f*cock)
                }
                seal(left)
                seal(right)
            }
            TrailBoss.ORBIT -> {
                // The chant drives five readable silhouettes. A high open hand,
                // opposed palms, a vertical seal, crossed wrists, then a flick.
                val t=s.age
                val turn=ease(t,.04f,.51f)
                val open=ease(t,1.41f,3.45f)
                val pray=ease(t,4.70f,5.65f)
                val cross=ease(t,6.31f,OrbitTiming.MERGE)
                val draw=ease(t,8.67f,9.58f)
                val snap=ease(t,OrbitTiming.FLICK-.23f,OrbitTiming.FLICK+.14f)
                // One flick. Close the fingers on the recoil and hold the
                // extended arm, lowered fist and gaze while the orb spins.
                val aim=ease(t,10.79f,12.21f)
                val curl=ease(t,OrbitTiming.RECLOSE-.20f,OrbitTiming.RECLOSE+.20f)
                val press=cross*(1f-draw)
                val spin=sin((t-2.5f)*2.73f)*open*(1f-pray)
                val land=bump(s.outro,.53f,.68f,.95f)*(if(s.failed).16f else 1f)
                val float=ease(t,.37f,3.10f)*(1f-ease(s.outro,.04f,.67f))
                val kick=bump(t,OrbitTiming.FIRE-.04f,OrbitTiming.FIRE+.16f,OrbitTiming.IMPACT)
                a.lift=float*(.151f+.017f*sin(2.38f*t)-.065f*press+.051f*draw+.035f*kick)
                a.z=w*(-.046f*press-.083f*kick)
                a.roll=w*(.088f*spin+.108f*press-.039f*draw)
                a.yaw=w*(.475f*turn*(1f-open)+.137f*spin+.128f*press+.085f*draw+.29f*aim)
                a.pitch=w*(-.076f*open+.109f*pray+.275f*press+.044f*draw+.15f*aim-.091f*kick)
                a.press=w*(.072f*press-.018f*open-.035f*kick)+.075f*land
                a.startle=0f
                a.squint=w*(.19f*turn*(1f-open)+.62f*press)
                a.focus=w*(.42f*open-.19f*draw)
                val voice=if(OrbitTiming.chant(t).isNotEmpty())(.52f+.48f*sin(19f*t)) else 0f
                a.jaw=w*(.052f+.146f*voice+.081f*kick)
                fun gesture(h:Hand){
                    val lead=h===left
                    fun key(rest:Float,high:Float,wide:Float,seal:Float,low:Float,pinch:Float,
                            flick:Float,hold:Float=flick):Float =
                        rest+(high-rest)*turn+(wide-high)*open+(seal-wide)*pray+
                            (low-seal)*cross+(pinch-low)*draw+(flick-pinch)*snap+(hold-flick)*curl
                    val x=if(lead)key(.39f,.47f,.754f,.091f,.046f,.409f,.467f,.445f)
                        else key(.39f,.39f,.754f,.091f,.026f,.427f,.411f)+.242f*bump(t,8.73f,9.14f,9.57f)
                    val y=if(lead)key(.86f,1.235f,1.13f,1.033f,.756f,1.087f,1.12f,1.235f)
                        else key(.86f,.78f,1.13f,1.033f,.965f,.70f,.68f)
                    val z=if(lead)key(.36f,.302f,.206f,.465f,.565f,.407f,.646f,.612f)
                        else key(.36f,.27f,.206f,.465f,.508f,-.252f,-.309f)
                    h.reach(x,y+.183f*h.side*spin,z-.059f*kick)
                    h.yaw=if(lead)key(0f,-.74f,.81f,1.39f,.16f,.17f,.19f,.17f)-.355f*aim
                        else key(0f,.32f,-.81f,-1.39f,-.24f,.66f,.72f)
                    h.pitch=if(lead)key(0f,-.28f,-.73f,.18f,2.74f,-.14f,.095f,-.14f)
                        else key(0f,-.18f,-.73f,.18f,.08f,-.38f,-.51f)
                    h.bank=if(lead)key(0f,.42f,.69f,-.07f,.025f,.04f,-.21f,.04f)
                        else key(0f,-.9f,-.69f,.07f,1.48f,-1.34f,-1.63f)
                }
                gesture(left)
                gesture(right)
            }
            TrailBoss.ECHO -> {
                // Carry one continuous line from the raised finger into the shot.
                // The free hand opens behind the hip to counterbalance the lunge.
                val t = s.age
                val raise = ease(t,.04f,.45f)
                val gather = ease(t,1.65f,2.32f)
                val hold = raise*(1f-gather)
                val dip = bump(t,.02f,.21f,.51f)
                val load = bump(t,1.65f,2.31f,EchoTiming.FIRE)
                val launch = ease(t,2.24f,EchoTiming.FIRE)
                val drift = hold*sin(4.6f*t)
                val recoil = echoRecoil(s)
                a.x = w*(.074f*hold-.018f*gather+.005f*drift)
                a.z = -w*(.038f*dip+.073f*load+.041f*impact+.064f*recoil+.146f*repel)
                a.roll = w*(-.078f*hold+.011f*drift+.111f*repel)
                a.yaw = w*(.24f*dip+.138f*hold+.147f*load-.127f*launch-.038f*recoil+.17f*repel)
                a.pitch = w*(.18f*dip+.04f*hold+.121f*load+.061f*launch-.102f*impact-.106f*recoil-.26f*repel)
                a.press = w*(.073f*dip+.021f*hold+.085f*load+.044f*gather-.071f*impact+.033f*recoil+.072f*end)
                a.focus = w*(.16f+.71f*gather)*(1f-repel)
                a.crook = w*.29f*hold
                a.squint = w*(.39f*dip+.13f*hold+.31f*load+.29f*recoil)
                a.jaw = w*(.098f+.082f*hold+.30f*launch+.25f*impact+.14f*recoil)
                val lower = ease(s.outro,.10f,.78f)
                val point = launch*(1f-lower)
                left.reach(.532f-.173f*raise+.032f*load-.088f*point+.147f*lower,
                    .812f+.191f*raise+.008f*drift+.163f*load+.077f*point+.017f*recoil-.24f*lower,
                    .244f+.197f*raise-.102f*load+.128f*point-.059f*recoil-.187f*lower-.07f*repel)
                // IndexL's long axis is +Y. Cancel torso rotation during recoil
                // so the tip keeps pointing along the descending (+Z) beam.
                left.yaw = -a.yaw-.446f*point
                left.pitch = -a.pitch+1.705f*point
                left.bank = -a.roll*(1f-point)
                right.reach(.394f+.151f*raise+.041f*gather+.041f*repel,
                    .855f-.109f*raise-.059f*gather+.037f*recoil,
                    .361f-.189f*raise-.221f*gather-.07f*point+.095f*lower)
                right.yaw = .34f*hold+.86f*gather
                right.pitch = -.63f*hold-.37f*gather
                right.bank = -1.22f*hold-1.78f*gather
            }
        }
    }

    companion object {
        // Centre of the rounded cap of the IndexL sculpt, relative to its wrist.
        val ECHO_TIP = V(.063f,.143f,.011f)
        fun pointing(s:BossSurge?) = s?.kind==TrailBoss.ECHO && s.age>=.17f && s.outro<.68f

        // Only the rendered figures step back. Never move the head pose or
        // the sampled striking surfaces a player needs to reach for returns.
        fun stageShift(s:BossSurge?, turn:Quat, size:Float):V {
            val retreat=when(s?.kind){
                TrailBoss.ECHO->V(.88f*size,0f,-2.13f*max(.80f,size))*ease(s.age,1.61f,2.50f)
                TrailBoss.ORBIT->{
                    // Fixed firing line from the open palms through release.
                    // Only the arm extends. The launch pushes the caster back.
                    val distance=1.33f*ease(s.age,.89f,3.23f)+
                        .415f*ease(s.age,OrbitTiming.FIRE,OrbitTiming.IMPACT+.57f)
                    V(0f,0f,-distance)*max(.80f,size)
                }
                TrailBoss.RIFT->V.ZERO
                else->return V.ZERO
            }
            return turn.rotateVector((retreat+SurgeRetreat.offset(s)*size)*(1f-ease(s.outro,.32f,1f)))
        }

        private fun ease(t: Float, from: Float, to: Float): Float {
            val f=((t-from)/(to-from)).coerceIn(0f,1f)
            return f*f*(3f-2f*f)
        }
        private fun bump(t: Float, a: Float, b: Float, c: Float) =
            ease(t,a,b)*(1f-ease(t,b,c))

        // Both fighters recoil from the same measured return punch.
        fun echoRecoil(s: BossSurge): Float {
            if (s.releaseAge < 0f) return 0f
            val pulse = if (s.settling) 0f else .44f*bump(s.beatProgress,0f,.24f,.74f)
            val returned = if (s.lastSuccess) bump(s.answerAge,0f,.08f,.34f) else 0f
            return max(pulse,returned)
        }

        fun lowerWrist(s: BossSurge, side: Float): V {
            // The second pair frames the body and stays below the seal.
            val wide = ease(s.age,RiftTiming.RISE,RiftTiming.ALTAR_READY)
            val flare = ease(s.age,RiftTiming.ALTAR_READY,RiftTiming.SEAL_READY)
            val wave = flare*sin(3.4f*(s.age-RiftTiming.SEAL_READY))
            return V(side*(.49f+.285f*wide+.097f*flare+.009f*wave),
                .622f-.15f*wide+.16f*flare+.032f*wave,
                .407f-.24f*wide+.067f*flare-.019f*wave)
        }
    }
}

/** The companion stays on the side of its last assist. Both arms are
 * articulated separately so the inside palm can meet the shared stream. */
internal class CompanionCast {
    var weight=0f; private set
    var load=0f; private set
    var gather=0f; private set
    var send=0f; private set
    var recoil=0f; private set
    private var flinch=0f

    fun sample(s:BossSurge?) {
        if(s==null){weight=0f;return}
        fun ramp(t:Float,from:Float,to:Float):Float{
            val x=((t-from)/(to-from)).coerceIn(0f,1f)
            return x*x*(3f-2f*x)
        }
        weight=ramp(s.age,.03f,.55f)*(1f-ramp(s.outro,.28f,.96f))
        gather=ramp(s.age,1.65f,2.32f)
        load=ramp(s.age,.17f,1.39f)*(1f-gather)
        send=ramp(s.age,2.32f,EchoTiming.FIRE)
        recoil=SurgePose.echoRecoil(s)
        flinch=if(s.passed)ramp(s.outro,0f,.28f) else 0f
    }

    fun shoulder(side:Int,size:Float,range:Float):V {
        val back=(.276f+.25f*load+.091f*recoil+.305f*flinch)*size
        // Reserve room for the longest digit even in a small ring.
        return V(side*(.946f-.13f*load-.105f*gather+.071f*flinch)*size,
            (.212f+.198f*load+.029f*send-.122f*flinch)*size,
            -max(back,.445f+.783f*size-range))
    }
    // The companion GLB has unequal segments. Solve their common hinge
    // against the blended wrist, preserving both lengths through the push.
    fun elbow(shoulder:V,wrist:V,s:Float,inside:Boolean):V {
        val delta=wrist-shoulder
        val distance=delta.length().coerceAtLeast(.001f)
        val axis=delta/distance
        val pole=if(inside)V(.49f*s,-.9f,-.65f) else V(.22f*s,-.15f,-1f)
        val bend=pole-axis*V.dot(axis,pole)
        val along=(distance*distance+.373f*.373f-.424f*.424f)/(2f*distance)
        val arc=sqrt((.373f*.373f-along*along).coerceAtLeast(0f))
        return shoulder+axis*along+bend*(arc/bend.length().coerceAtLeast(.001f))
    }

    fun wrist(s:Float,inside:Boolean):V = if(inside)
        V(s*(.461f+.097f*load-.164f*gather+.081f*send),-.318f+.557f*load+.211f*gather+.089f*send,
            .347f-.13f*load+.182f*gather+.229f*send-.117f*recoil-.217f*flinch)
    else V(s*(.79f+.051f*send),-.374f+.683f*load+.232f*send,.113f-.217f*load-.32f*send)
}
