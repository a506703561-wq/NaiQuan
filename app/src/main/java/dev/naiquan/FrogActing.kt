package dev.naiquan

import kotlin.math.*

/** Additional acting on top of the authored form and the contact springs.
 * Positions are in the puppet's local metres. All changes are applied before
 * FrogRig samples the hittable surface. Nothing here moves the viewer. */
internal class FrogActing {
    enum class Hands {
        REST, WAVE, HEART, RUB, DARE, DANCE, COVER, COIL, DRAW, CROSS,
        SEAL, GATHER, PARRY, FLAIL, CRADLE, FLOWER, CAMERA, STEADY, PUSH, PULSE, BROKEN, SURGE
    }

    var x=0f; var z=0f; var lift=0f
    var pitch=0f; var yaw=0f; var roll=0f; var press=0f
    var focus=0f; var crook=0f; var startle=0f; var jaw=0f; var squint=0f
    var giggle=false
    var pose=Hands.REST
    var weight=0f; var beat=0f; var lead=1f
    var pawLift=0f
    var strainL=0f; var strainR=0f
    var anger=0f; private set
    var fatigue=0f; private set
    var rhythm=0f; private set
    var clench=0f; private set
    // Only the attack animation can borrow another school. Surface geometry,
    // bone layout, armour, and the next ordinary beat belong to the host.
    var technique=1; private set

    private var last:Fight?=null
    val entry=FrogEntrance()
    val cast=SurgePose()
    private var entranceMood=0
    private var moodSerial=-1
    private var moodStart=0f
    private var clash=10f
    private var domainAt=-1f
    private var gathered=false
    private var altitude=0f
    private var descent=0f
    private var falling=false
    private var idleHop=false
    private var leapType=0

    fun battle(f:Fight,clash:Float,rare:Boolean,previousWin:Boolean){
        if(last!==f){
            last=f
            moodSerial=-1
            domainAt=-1f;gathered=false
            altitude=0f;descent=0f;falling=false;idleHop=false;leapType=0
        }
        this.clash=clash
        entranceMood=when {
            f.training || f.level==22->0
            f.introMood!=0->f.introMood
            rare->2
            previousWin->1
            else->0
        }
    }
    private fun ease(t:Float,a:Float,b:Float):Float{
        val u=((t-a)/(b-a)).coerceIn(0f,1f)
        return u*u*(3f-2f*u)
    }
    private fun bump(t:Float,a:Float,b:Float,c:Float)=ease(t,a,b)*(1f-ease(t,b,c))
    private fun arc(t:Float,a:Float,b:Float):Float{
        val u=((t-a)/(b-a)).coerceIn(0f,1f)
        return 4f*u*(1f-u)
    }
    private fun arms(style:Hands,amount:Float,phase:Float){
        pose=style
        weight=amount.coerceIn(0f,1f)
        beat=phase
    }

    fun sample(f:Fight?,k:Int,act:String,p:Float,side:Int,time:Float,dt:Float){
        x=0f;z=0f;lift=0f;pitch=0f;yaw=0f;roll=0f;press=0f
        focus=0f;crook=0f;startle=0f;jaw=0f;squint=0f;giggle=false
        pose=Hands.REST;weight=0f;beat=0f;lead=if(side<0)-1f else 1f;pawLift=0f
        strainL=0f;strainR=0f
        anger=0f;fatigue=0f;rhythm=0f;clench=0f
        technique=k
        if(f?.phase!=Phase.INTRO)entry.leave()
        if(f==null){
            last=null
            lobby(act,p,time)
            return
        }
        when(f.phase){
            Phase.INTRO->entry.sample(this,f,p,entranceMood)
            Phase.VICTORY->if(f.won && !f.firstSecretWin)defeat(f)
            Phase.FIGHT->{
                f.surge?.let {
                    cast.sample(this,it)
                    return
                }
                if(act=="punch" || act=="hug"){
                    val mix=f.chaos
                    technique=when{
                        mix!=null && mix.borrowed(f.move)->mix.school
                        f.domain && f.move.startsWith("赫")->6
                        f.domain && f.move.startsWith("苍")->10
                        else->k
                    }
                }
                fight(f,k,act,p,time,dt.coerceIn(0f,.08f))
                balance(f,k)
                temperament(f,k,act)
            }
            else->Unit
        }
    }

    /** Use only free beats. No mood can point a wrist at an invented target
     * or add a second windup to an incoming attack. A hidden transition waits
     * for the first visible beat, but a resumed mood never winds up twice. */
    private fun temperament(f:Fight,k:Int,act:String){
        if(f.mood==Mood.NORMAL){
            moodSerial=-1
            return
        }
        if(!f.moodVisible || pose!=Hands.REST ||
            (act!="idle" && !(act=="guard" && f.guarding)) || altitude>.006f ||
            f.guard!=Guard.NONE || f.ultimateCharging ||
            f.weaving || f.feinting || f.tauntReaction!=0 || f.comboTime>.56f ||
            f.counter>0f || f.rescue || clash<.48f)return
        if(moodSerial!=f.moodSerial){
            moodSerial=f.moodSerial
            moodStart=f.moodAge
        }
        val age=(f.moodAge-moodStart).coerceAtLeast(0f)
        val weight=ease(age,0f,.15f)*ease(f.moodRemaining,0f,.074f)
        if(weight<=0f)return
        val compact=k in 2..4
        val cadence=when(k){
            2,4,6,10,11->1.17f
            3,7,8,12->.85f
            else->1f
        }
        val body=weight*(if(f.guarding).53f else 1f)
        if(f.mood==Mood.ANGRY){
            anger=weight
            // A matched pair of fists gathers low and rebounds vertically.
            // No lead hand, no forward thrust and no suggestion of a dodge.
            clench=bump(age,0f,.17f,.40f)
            val spring=bump(age,.17f,.34f,.52f)
            rhythm=.5f-.5f*cos(12.1f*cadence*age)
            press+=body*((if(compact).048f else .032f)+.013f*rhythm+.045f*clench-.021f*spring)
            pitch+=body*((if(k==4).051f else .082f)+.025f*clench)
            z+=body*(.017f-.034f*clench)
            lift+=body*(.009f+.012f*(1f-rhythm)+.019f*spring)
            focus=max(focus,weight*(.84f+.12f*clench))
            squint=max(squint,.085f*weight*rhythm)
        }else{
            fatigue=weight
            // The chest sinks as the mouth opens. Keep the breathing cadence
            // independent of guard changes, and ease the last breath out.
            rhythm=.5f-.5f*cos(7.15f*cadence*age)
            val recoil=bump(age,0f,.23f,.61f)
            z-=body*(.021f+.018f*rhythm+.029f*recoil)
            press+=body*(.019f+(if(compact).042f else .028f)*rhythm)
            pitch+=body*(.036f+.046f*rhythm-.087f*recoil)
            lift+=body*.012f*(1f-rhythm)
            squint=max(squint,weight*(.21f+.22f*rhythm))
            jaw=max(jaw,weight*(.16f+.77f*rhythm))
        }
    }

    /** A high meter strains the stance. Only an actual break releases both
     * arms. Use the fight clock so a paused round cannot spend the reaction. */
    private fun balance(f:Fight,k:Int){
        if(f.domain || f.rescue || f.overtime || f.transforming || f.flight>0f || f.taunting)return
        if(f.follow!=Follow.NONE){
            val age=f.breakStartAge
            // Direct practice starts with a target. It didn't break the opponent.
            if(f.breakStartId<=0 || !age.isFinite())return
            // Recoil, fold, then settle during the short run-in. Leave the
            // torso and flanks exposed with the target stable once it goes live.
            val recoil=if(f.followReady)0f else bump(age,0f,.064f,.173f)
            val fold=if(f.followReady)0f else bump(age,.052f,.176f,.346f)
            val release=ease(age,0f,.096f)
            pitch+=-.117f*recoil+.171f*fold+.032f*release
            press+=-.048f*recoil+.124f*fold+.026f*release
            startle=max(startle,.77f*recoil)
            squint=max(squint,.67f*fold)
            arms(Hands.BROKEN,release,recoil)
            return
        }
        if(f.breakValue<=0f)return
        val age=f.breakGainAge
        val gain=if(f.breakGainId>0 && age.isFinite())f.breakGainAmount else 0f
        val value=(f.breakValue-gain*(1f-ease(age,0f,.115f))).coerceIn(0f,100f)
        val load=ease(value,0f,100f)
        val critical=if(f.breakValue>=75f)ease(value,68f,98f) else 0f
        // Keep the attack silhouette, guard reticle, and any locked stance
        // intact. A full counter meter still needs the player's answer.
        if(f.guard!=Guard.NONE || f.breakLocked || f.armored){
            focus=max(focus,.37f*load+.15f*critical)
            return
        }
        if(f.enemyDazed || f.weaving || f.feinting || f.tauntReaction!=0)return
        val duration=f.phaseTime
        val breath=sin(6.7f*duration)
        val strain=load*(.55f+.113f*breath)+critical*(.28f+.061f*sin(30f*duration))
        val waiting=f.breakGate!=Gate.NONE || f.counter>0f
        val mobility=if(waiting || f.guarding).27f else 1f
        val part=f.breakGainPart
        val side=when(part){
            Part.LEFT->-1f
            Part.RIGHT->1f
            null->0f
            else->if(f.punchLeft)-1f else 1f
        }
        // A short off-axis give, then one smaller correction, distinct from
        // the local skin spring. Parry gains use the existing parry gesture.
        val beat=if(gain>0f && part!=null && age<.26f){
            val amp=(.38f+gain/48f+.18f*critical).coerceAtMost(1f)
            amp*(bump(age,0f,.058f,.164f)-.29f*bump(age,.113f,.182f,.26f))
        }else 0f
        val wobble=beat*mobility
        pitch+=mobility*strain*.064f+when(part){
            Part.HEAD->-.077f*wobble
            Part.BELLY->.064f*wobble
            else->.022f*wobble
        }
        press+=mobility*strain*(if(k==3).077f else .037f)+.031f*wobble
        yaw+=.061f*wobble*side
        roll+=mobility*(.025f*critical*sin(8.5f*duration)-.084f*beat*side)
        focus=max(focus,.31f*load+.23f*critical)
        crook+=.20f*critical*breath
        if(pose==Hands.REST){
            strainL=(strain+beat*(if(side<0f).89f else .19f)).coerceIn(0f,1.32f)
            strainR=(strain+beat*(if(side>0f).89f else .19f)).coerceIn(0f,1.32f)
        }
    }

    private fun lobby(act:String,p:Float,t:Float){
        val rise=ease(p,0f,.22f)*(1f-ease(p,.78f,1f))
        when(act){
            "heart"->{
                arms(Hands.HEART,rise,p)
                roll=.104f*rise;lift=.024f*arc(p,.18f,.46f)
                squint=.79f*bump(p,.27f,.4f,.63f)
            }
            "pet"->{
                squint=.90f*rise;roll=.16f*rise*sin(7f*p)
                pitch=.13f*rise;press=.076f*rise
                arms(Hands.CRADLE,rise,p)
            }
            "poke","pat"->{
                val kick=bump(p,0f,.22f,.62f)
                press=.114f*kick-.064f*bump(p,.27f,.56f,.96f)
                pitch=-.153f*kick;startle=.73f*kick
                jaw=if(act=="poke").69f*kick else .21f*kick
                arms(Hands.RUB,rise,p)
            }
            "wave"->{
                arms(Hands.WAVE,rise,p)
                roll=.108f*rise*sin(p*13f);crook=.56f*rise
            }
            "dare"->{
                arms(Hands.DARE,rise,p)
                yaw=-.28f*rise;pitch=.12f*rise;crook=.68f*rise
                lift=.049f*arc(p,.15f,.39f)
            }
            "challenge"->{focus=.81f+.19f*ease(p,0f,.12f);press=.064f*bump(p,0f,.18f,.50f)}
            "invite"->{crook=.46f*sin(t*2.17f);roll=.073f*crook}
        }
    }

    private fun fight(f:Fight,k:Int,act:String,p:Float,time:Float,dt:Float){
        if(act=="assist" && f.rikaAssist){
            // Yield the striking lane to Rika. Only one attack reaches the player.
            val call=ease(p,0f,.23f)*(1f-ease(p,.75f,1f))
            x-=.065f*lead*call
            z-=.062f*call
            yaw+=lead*.14f*call
            pitch+=.06f*call
            focus=call
            arms(Hands.CROSS,call,p)
            return
        }
        if(technique in 2..4 || altitude>0f)leap(f,act,p,dt)
        else { idleHop=false;leapType=0 }
        if(!f.domain){domainAt=-1f;gathered=false}
        else if(domainAt<0f)domainAt=f.phaseTime
        val stamp=f.phaseTime-domainAt
        val incoming=f.guard!=Guard.NONE
        val ultimate=f.domain && f.move.startsWith("无量蛙处")
        if(!f.ultimateCharging && !ultimate)gathered=false
        val hitStop=clash<.48f && !incoming && !f.transforming && !f.guarding &&
            !f.ultimateCharging && f.follow==Follow.NONE && f.flight==0f
        if(hitStop){
            val shock=bump(clash,.018f,.151f,.48f)
            val compress=bump(clash,0f,.064f,.159f)
            press+=.13f*compress-.063f*shock
            pitch-=.31f*shock
            z-=.058f*shock
            startle=.72f*shock
            arms(Hands.PARRY,shock,clash/.48f)
        }
        // A combo can land without interrupting a protected move. Preserve
        // the local contact spring but do not turn the next tell away or
        // bounce a live follow-up target out from under the player's hand.
        if(f.comboTime>.56f && !incoming && !f.transforming && !f.guarding &&
            !f.taunting && !f.ultimateCharging && f.follow==Follow.NONE)combo(f)
        when{
            f.transforming->switch(f)
            f.ultimateCharging->{
                val t=f.ultimateCharge
                gathered=true
                arms(Hands.GATHER,1f,t)
                focus=.72f+.26f*t
                press+=.05f+.085f*t
                pitch+=.105f*t
            }
            f.domainRescue || ultimate && gathered->{
                // The wrists already meet at the orb. Do not drop them
                // behind the hips and wind up again when the QTE opens.
                val fire=ease(p,.42f,1f)
                focus=1f
                press+=.135f*(1f-fire)
                pitch+=.105f+.025f*fire
                arms(Hands.PULSE,1f,.57f+.43f*fire)
                return
            }
            f.domain && stamp<1.1f && !incoming && f.counter<=0f && !f.enemyDazed->{
                val join=ease(stamp,0f,.39f)*(1f-ease(stamp,.81f,1.1f))
                arms(Hands.SEAL,join,stamp)
                focus=join;pitch+=.143f*join
                squint=.91f*bump(stamp,0f,.42f,.76f)
            }
            f.willRebound || f.ropeAttack || f.rageAttack->{
                val warn=if(f.willRebound)ease(f.flight,.17f,.48f) else 1f
                val coil=if(f.willRebound)warn else 1f-ease(p,.14f,.62f)
                focus=warn
                crook=if(f.rageAttack)0f else .32f*warn
                press+=.103f*coil
                pitch+=.16f*coil
                // The side is only drawn on landing, never predict a right
                // hook while the opponent is still bouncing off the ropes.
                if(f.guard==Guard.LEFT || f.guard==Guard.RIGHT){
                    yaw+=lead*.17f*coil
                    arms(Hands.COIL,coil,p)
                }else if(act!="hug")arms(Hands.COVER,coil,p)
            }
            f.enemyDazed && !incoming && !f.taunting && f.flight==0f && f.follow==Follow.NONE->{
                val sway=sin(5.8f*time)
                squint=.42f+.19f*sway
                pitch+=.072f+.028f*sway
            }
            f.tauntPart==Part.HEAD->{
                val t=1f-f.openingFraction
                val amount=ease(t,0f,.08f)
                pitch+=.114f*amount;roll+=.081f*sin(time*7f)
                z+=.088f*amount;crook=.86f*amount
                arms(Hands.DARE,amount,t*3f)
            }
            f.tauntPart==Part.CHEST->{
                val rhythm=sin(time*8.5f)
                roll+=.169f*rhythm;yaw+=.25f*cos(time*8.5f)
                lift+=.066f*abs(rhythm);jaw=.47f
                arms(Hands.DANCE,1f,time*8.5f)
            }
            f.tauntReaction==1 && !f.guarding->{
                press+=.06f*cos(15f*time);lift+=.063f*max(0f,sin(time*15f))
                focus=.92f;arms(Hands.COVER,.72f,time)
            }
            f.tauntReaction==2 && !f.guarding->{yaw+=.54f;crook=-.73f;arms(Hands.STEADY,.69f,time)}
            f.weaving->{
                // No attack side exists during a slip. Follow the signed
                // lateral step, fading the lean as the fighter recentres.
                val slip=(f.side/.16f).coerceIn(-1f,1f)
                roll-=.182f*slip;pitch+=.094f*abs(slip);focus=.68f*abs(slip)
            }
            f.feinting->{
                crook=-.64f*ease(f.distance,0f,.10f)
                yaw-=(f.side/.065f).coerceIn(-1f,1f)*.13f
            }
        }
        if(incoming)windup(f,k,act,p)
    }

    /** Use the actual QTE phase, including the hold in an elite hug. A hit
     * stop can slow breathing but must not delay the imminent attack. */
    private fun windup(f:Fight,k:Int,act:String,p:Float){
        if(f.armored){
            val brace=1f-ease(p,.29f,.65f)
            focus=max(focus,.63f+.32f*brace)
            press+=.046f*brace
        }
        if(act=="hug"){
            // Shift away from the exposed flank to turn it towards the player.
            // Both the target and its plate stop with the outstretched arms.
            val side=when(f.opening){Part.LEFT->-1f;Part.RIGHT->1f;else->0f}
            val shift=side*ease(p,0f,.40f)*(1f-ease(p,.62f,.98f))
            x-=.078f*shift
            yaw-=.17f*shift
            return
        }
        if(act!="punch")return // The four-beat flurry owns its entire silhouette.
        val lateral=f.guard==Guard.LEFT || f.guard==Guard.RIGHT
        val sweep=f.dodge==Dodge.DUCK && lateral
        if(sweep){
            val pull=bump(p,0f,.39f,.76f)
            val cross=bump(p,.52f,.86f,1f)
            roll-=lead*(.128f*pull-.07f*cross)
            yaw+=lead*(.14f*pull-.11f*cross)
            x+=.052f*lead*pull
        }
        val attack=when{
            f.move.startsWith("赫")->Hands.PUSH
            f.move.startsWith("苍")->Hands.DRAW
            f.move.startsWith("茈") || f.move.startsWith("无量蛙处")->Hands.PULSE
            technique in 2..4 && k !in 2..4->Hands.STEADY
            f.guard==Guard.FRONT && f.dodge==Dodge.NONE && k !in 2..4->Hands.PULSE
            else->return
        }
        // A back-folded hand first goes outside the hip. Blending straight
        // into a two-hand sign from behind the torso would pass through it.
        val rear=(k==7 || k==10 || k==11) && !f.ropeAttack
        val amount=if(rear)ease(p,.19f,.44f) else ease(p,0f,.24f)
        if(amount>0f)arms(attack,amount,p)
        if(attack==Hands.DRAW && lateral)yaw+=lead*(.16f*bump(p,.08f,.37f,.64f)
            -.17f*bump(p,.53f,.83f,1f))
        if(attack==Hands.PULSE)press+=.11f*bump(p,.18f,.54f,.85f)
    }

    private fun combo(f:Fight){
        val t=1.25f-f.comboTime
        val gain=if(f.combo.endsWith("+"))1f else .58f
        val fade=(1f-ease(t,.29f,.67f))*gain
        when{
            f.combo.startsWith("肚皮弹簧")->{
                lift+=.146f*gain*arc(t,.03f,.43f)
                press+=gain*(.12f*bump(t,0f,.04f,.12f)-.108f*bump(t,.07f,.19f,.42f))
            }
            f.combo.startsWith("奶蛙回旋")->{
                // One turn in the finishing hook's direction. The shoulders
                // catch up after the head, then settle with a small check.
                // A later jab must not reverse this already committed turn.
                val side=if(f.comboLeft)1f else -1f
                val strength=gain*if(f.flight>0f || f.counter>0f).52f else 1f
                val sweep=bump(t,0f,.122f,.36f)
                val lean=bump(t,.024f,.159f,.399f)
                val check=bump(t,.261f,.372f,.531f)
                yaw+=side*strength*(.58f*sweep-.095f*check)
                roll-=side*strength*(.154f*lean-.029f*check)
                x+=side*strength*.029f*lean
                pitch-=strength*.072f*sweep
                crook+=side*strength*.57f*lean
            }
            f.combo.startsWith("摇头晃脑")->{
                yaw+=.42f*fade*sin(28f*t)
                roll+=.105f*fade*sin(31f*t)
            }
        }
    }

    private fun switch(f:Fight){
        val t=f.transformProgress
        val reach=ease(t,0f,.47f)
        val twist=bump(t,0f,.63f,1f)
        focus=reach
        if(f.level==22){
            // A short tell varies with the form to come. It can still be hit.
            press+=if(f.switchTo in 2..4).161f*twist else .08f*twist
            yaw+=(if(f.switchTo%2==0).49f else -.49f)*twist
            crook=.54f*twist
            arms(when(f.switchTo){5->Hands.HEART;12->Hands.CRADLE;2,3,4->Hands.COIL;else->Hands.CROSS},twist,t)
        }else if(f.switchTo==10){
            yaw-=.83f*twist;roll-=.121f*twist
            pitch+=.18f*twist
            arms(Hands.DRAW,reach,t)
        }else{
            arms(Hands.CROSS,reach,t)
            press+=.124f*bump(t,0f,.46f,.75f)-.08f*bump(t,.53f,.77f,1f)
            lift+=.114f*arc(t,.52f,1f)
            pitch-=.217f*twist
            squint=.91f*bump(t,.12f,.43f,.75f)
        }
    }

    private fun leap(f:Fight,act:String,p:Float,dt:Float){
        val k=technique
        val attack=k in 2..4 && act=="punch" && !f.ultimateCharging
        val idle=k in 2..4 && act=="idle" && !f.enemyDazed && !f.transforming &&
            !f.retreating && !f.weaving && !f.feinting && f.tauntReaction==0 &&
            f.comboTime<=.56f && clash>=.48f && !f.rescue &&
            (f.mood==Mood.NORMAL || !f.moodVisible)
        val cycle=(f.phaseTime+.29f*k)%2.3f
        // A parry, guard or borrowed technique may end in the middle of an
        // idle cycle. Wait for the next take-off instead of spawning in air.
        if(!idle)idleHop=false
        else if(cycle<.10f || cycle>=.56f)idleHop=true
        val airborne=when{
            !attack && !idleHop->0f
            !attack->arc(cycle,.10f,.56f)
            k==2->.39f*arc(p,.03f,.29f)+arc(p,.34f,1f)
            k==3->arc(p,.55f,1f)
            else->arc(p,.37f,1f)
        }
        if(attack){
            val load=bump(p,.14f,.31f,.48f)
            press+=when(k){
                2->.17f*load-.13f*airborne
                3->-.115f*airborne
                else->.153f*load-.102f*airborne
            }
            pitch+=if(k==4) .182f*load-.188f*airborne else -.07f*airborne
            z+=.057f*airborne
            if(k==3 && (f.guard==Guard.LEFT || f.guard==Guard.RIGHT)){
                // A sideways spring has no lead hand to identify its side.
                val bank=lead*bump(p,0f,.46f,.93f)
                x+=.089f*bank
                roll-=.183f*bank
            }else if(k==4 && f.move.endsWith("折返飞扑")){
                // Pull back and plant first, without feigning the wrong side.
                z-=.088f*load
                x+=.06f*lead*bump(p,.14f,.47f,.90f)
                roll-=.10f*lead*load
            }
            pawLift=airborne
        }
        val h=when(k){2->.244f;3->.138f;else->.333f}
        val target=airborne*h*(if(attack)1f else .54f)
        // A parry can interrupt a leap anywhere on the arc. Finish the
        // descent instead of snapping the torso and its targets to the floor.
        val type=when{attack->k;idleHop->-k;else->0}
        if(leapType!=type && altitude>.01f)falling=true
        if(falling && target<altitude){
            descent-=12f*dt
            altitude=max(target,altitude+descent*dt)
            if(altitude<=target)falling=false
        }else{
            if(dt>0f)descent=((target-altitude)/dt).coerceIn(-2.6f,.65f)
            altitude=target
            falling=false
        }
        leapType=type
        lift+=altitude
    }

    private fun defeat(f:Fight){
        if(OrbitDefeat.active(f)){
            cast.left.relax()
            cast.right.relax()
            arms(Hands.SURGE,ease(f.phaseTime,.06f,OrbitDefeat.CUT-.04f),0f)
            squint=ease(f.phaseTime,.34f,OrbitDefeat.CUT-.04f)
            return
        }
        val span=if(f.level>=19)4f else 3f
        val t=((f.phaseTime/span-.43f)/.57f).coerceIn(0f,1f)
        if(t<=0f)return
        val slump=ease(t,.07f,.71f)
        val wobble=bump(t,0f,.316f,.719f)
        when((f.introVariant+f.level)%3){
            0->{
                arms(Hands.FLAIL,wobble,t*17f)
                roll-=.52f*wobble;pitch+=.38f*slump
                squint=.92f*slump;press+=.16f*slump
            }
            1->{
                arms(Hands.RUB,slump,t)
                lift+=.127f*arc(t,.07f,.413f)
                pitch-=.3f*wobble;crook=.95f*slump
                press+=.21f*bump(t,.31f,.45f,.62f)
            }
            else->{
                arms(Hands.COVER,slump,t)
                yaw+=.43f*wobble;pitch+=.24f*slump
                squint=.96f*bump(t,.18f,.491f,.83f)
                crook=-.91f*ease(t,.648f,.94f)
            }
        }
    }
}
