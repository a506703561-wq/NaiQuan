package dev.naiquan

import dev.naiquan.FrogActing.Hands
import kotlin.math.*

/** One performance per puppet. Poses follow the entrance clock, so pausing,
 * slow frames or turning one's head cannot repeat a landing or move the ring.
 * Choreography uses fractions of the scene. Flight and recoil use seconds. */
internal class FrogEntrance {
    private class Action(val land:Float, val height:Float, val force:Float)

    companion object {
        private val acts=arrayOf(
            Action(.46f,.115f,.41f), // introduction
            Action(.466f,.30f,.78f), // lotus
            Action(.431f,.382f,.78f), // egg
            Action(.538f,.423f,.93f), // spring
            Action(.492f,.355f,.92f), // paws
            Action(.408f,.125f,.45f), // heart
            Action(.525f,.197f,.94f), // scarlet
            Action(.487f,.261f,1f), // dragon
            Action(.612f,.355f,.38f), // wings
            Action(.376f,.148f,.47f), // portrait
            Action(.614f,.317f,.73f), // azure
            Action(.824f,.326f,1f), // conjunction
            Action(.464f,.079f,.34f) // blossom
        )
        private val awake=Action(.587f,.43f,1f)
        private fun action(f:Fight)=when(f.level){
            0 -> acts[0]
            22 -> awake
            else -> acts[f.bout.form]
        }
        private fun phase(t:Float,a:Float,b:Float)=((t-a)/(b-a)).coerceIn(0f,1f)
        private fun smooth(t:Float,a:Float,b:Float):Float {
            val v=phase(t,a,b)
            return v*v*(3f-2f*v)
        }

        /** Distance added behind the fighting mark. Brake before the bell,
         * never overshoot into the player's space. */
        fun approach(f:Fight):Float {
            val p=(f.phaseTime/f.bout.intro).coerceIn(0f,1f)
            val land=action(f).land
            return .18f*(1f-smooth(p,0f,.28f))+
                .52f*(1f-smooth(p,land-.19f,land+.015f))+
                .16f*(1f-smooth(p,land,.937f))
        }
    }

    private var owner:Fight?=null
    private var previous=-1f
    var impact=0f; private set
    var fold=0f; private set
    var air=0f; private set
    var foot=0f; private set
    var wing=0f; private set
    var halo=0f; private set
    var wink=0f; private set
    var seat=0f; private set
    var twin=0f; private set
    var step=0f; private set

    fun leave(){
        owner=null
        previous=-1f
        impact=0f
    }

    private fun bump(t:Float,a:Float,b:Float,c:Float)=smooth(t,a,b)*(1f-smooth(t,b,c))

    fun sample(a:FrogActing,f:Fight,p:Float,mood:Int)=with(a){
        if(owner!==f || p<previous){owner=f;previous=-1f}
        impact=0f;foot=0f;fold=0f;wing=0f;halo=0f;wink=0f;seat=0f;twin=0f;step=0f
        val k=f.bout.form
        val act=action(f)
        val duration=f.bout.intro
        val land=act.land
        val seconds=(p-land)*duration
        val flight=sqrt(8f*act.height/9.81f)
        val leave=land-flight/duration
        val direction=if(f.introVariant==1)-1f else 1f
        lead=direction
        fun ease(from:Float,to:Float)=smooth(p,from,to)
        fun hit(from:Float,peak:Float,end:Float)=bump(p,from,peak,end)
        fun hold(from:Float,peak:Float,release:Float,end:Float)=ease(from,peak)*(1f-ease(release,end))
        fun hands(style:Hands,strength:Float,progress:Float=p){
            if(strength<=0f)return
            pose=style;weight=strength.coerceAtMost(1f);beat=progress
        }
        fun contact(at:Float,strength:Float){
            if(previous>=0f && previous<at && p>=at && (p-at)*duration<.16f)
                impact=max(impact,strength)
        }
        val load=bump(seconds,-flight-.47f,-flight-.115f,-flight)
        val settle=bump(seconds,0f,.089f,.284f)
        val rebound=bump(seconds,.105f,.258f,.474f)
        val rise=phase(seconds,-flight,0f)
        air=4f*rise*(1f-rise)
        lift=air*act.height
        press=act.force*(.135f*load-.074f*air+.168f*settle-.045f*rebound)
        pitch=act.force*(.114f*load-.13f*air+.16f*settle-.043f*rebound)
        squint=max(.8f*settle,.36f*load)
        focus=.72f*load
        startle=.57f*air
        contact(land,act.force)
        when {
            f.level==0 -> {
                hands(Hands.WAVE,hit(.01f,.16f,.31f),p*1.27f)
                hands(Hands.SEAL,hit(.51f,.615f,.74f)+hit(.74f,.811f,.94f))
                jaw=.42f*hit(.42f,.54f,.72f)
            }
            f.level==22 -> {
                // Unfold from meditation; wrists trail the rising body.
                seat=1f-ease(.175f,.246f)
                hands(Hands.SEAL,hold(.18f,.255f,.34f,.394f))
                hands(Hands.GATHER,hold(.39f,.45f,.533f,.563f),ease(.42f,.524f))
                hands(Hands.PARRY,hit(.562f,.60f,.651f))
                hands(Hands.CROSS,hold(.657f,.739f,.801f,.864f))
                hands(Hands.DARE,hit(.861f,.916f,.984f),(p-.861f)*6f)
                yaw=-.53f*hit(.217f,.361f,.52f)+.42f*hit(.64f,.768f,.891f)
                pitch+=.22f*hit(.245f,.425f,.539f)-.21f*hit(.61f,.701f,.805f)
                focus=max(focus,.98f*hold(.26f,.35f,.493f,.557f))
                jaw=.93f*hit(.621f,.699f,.776f)
            }
            k==1 -> {
                seat=1f-ease(.135f,.252f)
                hands(Hands.GATHER,hit(.174f,.311f,leave),ease(.175f,.327f))
                hands(Hands.PARRY,hit(leave,land-.021f,.535f))
                hands(Hands.DARE,hold(.566f,.663f,.771f,.854f),(p-.61f)*2.77f)
                hands(Hands.STEADY,hit(.849f,.906f,.985f))
                yaw=direction*(.51f*hit(.23f,.329f,.46f)-.26f*hit(.55f,.734f,.869f))
                crook=.76f*hit(.55f,.684f,.83f)
                pitch+=.157f*hit(.645f,.754f,.883f)
            }
            k==2 -> {
                // This model has no limbs. Cartwheel over its centre of
                // mass, then bounce twice with progressively lower energy.
                val flip=ease(leave-.011f,land+.008f)
                x=direction*(-.262f*hit(.0f,.312f,.456f)+.217f*hit(.377f,.475f,.61f))
                roll=direction*(.32f*hit(.06f,.277f,leave)-2f*PI.toFloat()*flip+
                    .31f*hit(land,.492f,.56f)-.23f*hit(.548f,.598f,.68f)+.145f*hit(.664f,.74f,.85f))
                fun skip(start:Float,height:Float,force:Float){
                    val length=sqrt(8f*height/9.81f)
                    val u=phase(seconds,start,start+length)
                    val arc=4f*u*(1f-u)
                    lift+=height*arc
                    press+=force*(.14f*bump(seconds-start-length,0f,.072f,.155f)-.054f*arc)
                    contact(land+(start+length)/duration,force)
                }
                skip(.154f,.158f,.53f)
                skip(.636f,.057f,.31f)
                jaw=max(air,.75f*hit(.618f,.681f,.79f))
                wink=direction*hit(.77f,.816f,.872f)
            }
            k==3 -> {
                // The coil winds in the opposite direction before it unwinds.
                val wind=hit(.061f,leave-.031f,leave+.036f)
                yaw=direction*(-1.32f*wind+2f*PI.toFloat()*ease(leave-.012f,land+.032f)+
                    .42f*hit(land,.612f,.715f)-.16f*hit(.68f,.747f,.821f))
                press+=.206f*wind-.105f*air+.12f*settle
                x=direction*(-.14f*wind+.124f*hit(leave,.556f,.723f))
                crook=-direction*.89f*hit(.55f,.665f,.808f)
                focus=max(focus,.85f*hit(.63f,.799f,.921f))
            }
            k==4 -> {
                // Low stalking steps, both paws tucked in flight, forepaws
                // plant before the hips settle.
                val prowl=hold(0f,.058f,.254f,.346f)
                step=direction*prowl*sin(p*52f)
                pawLift=air*(1f-smooth(rise,.55f,.935f))
                x=direction*(.283f*(1f-ease(leave-.06f,land))-.091f*hit(land,.564f,.689f))
                yaw=-direction*.53f*(1f-ease(.168f,land))
                pitch+=.08f*prowl-.157f*hit(.535f,.623f,.72f)
                jaw=.66f*hit(.556f,.616f,.684f)
                roll=direction*(.24f*air-.13f*hit(.53f,.632f,.809f))
            }
            k==5 -> {
                val heart=hold(.424f,.543f,.748f,.871f)
                hands(Hands.DANCE,hold(.047f,.151f,.29f,.40f),direction*(p-.13f)*15f)
                hands(Hands.HEART,heart)
                x=direction*(.158f*hit(.02f,.193f,.32f)-.146f*hit(.267f,.355f,.47f))
                roll=direction*(-.171f*hit(.053f,.201f,.343f)+.19f*hit(.25f,.386f,.492f)-.09f*heart)
                val pulse=hit(.534f,.586f,.65f)+.84f*hit(.661f,.714f,.798f)
                press-=.067f*pulse
                jaw=.51f*pulse
                wink=direction*hit(.682f,.729f,.761f)
            }
            k==6 -> {
                // Red throws the collected energy outward.
                hands(Hands.SEAL,hold(.043f,.165f,.28f,.346f))
                hands(Hands.COIL,hit(.34f,.423f,.497f))
                hands(Hands.PARRY,hold(.49f,.528f,.605f,.719f))
                hands(Hands.STEADY,hit(.755f,.831f,.965f))
                yaw=direction*(.82f*(1f-ease(.05f,.286f))-.67f*hit(.313f,.452f,.524f)+.305f*hit(.502f,.587f,.718f))
                focus=max(focus,.94f*hold(.21f,.34f,.508f,.806f))
                jaw=.76f*hit(.50f,.558f,.639f)
            }
            k==7 -> {
                val roar=hit(.507f,.641f,.793f)
                yaw=PI.toFloat()*(1f-ease(.075f,.408f))-.276f*hit(.37f,.455f,.599f)
                hands(Hands.CROSS,hit(.21f,.345f,.464f))
                hands(Hands.PARRY,hold(.457f,.551f,.68f,.82f))
                pitch+=.158f*hit(.12f,.246f,.372f)-.262f*roar+.133f*hit(.74f,.83f,.914f)
                jaw=roar
                squint=max(squint,.67f*roar)
                press-=.105f*roar
                focus=max(focus,.85f*hit(.766f,.846f,.971f))
            }
            k==8 -> {
                // Brake with two downstrokes. The halo lags the head at contact.
                val glide=hold(.112f,.284f,.451f,land)
                val down=hit(.14f,.235f,.328f)+hit(.34f,.462f,.574f)
                fold=1f-ease(.063f,.286f)
                wing=.454f*down-.25f*glide+.146f*settle
                halo=.85f*settle-.31f*rebound
                lift=.36f*(1f-ease(.344f,land))+.12f*down
                air=glide
                pitch=.087f*glide+.115f*settle
                roll=.103f*direction*glide
                hands(Hands.PARRY,glide)
                hands(Hands.SEAL,hold(.63f,.711f,.802f,.9f))
                pitch+=.181f*hit(.686f,.788f,.901f)
            }
            k==9 -> {
                val shutter=hit(.593f,.629f,.682f)
                hands(Hands.WAVE,hit(.008f,.13f,.281f),p*1.17f)
                hands(Hands.CAMERA,hold(.363f,.51f,.722f,.836f))
                x=direction*(.165f*hit(.033f,.184f,.395f)-.099f*hit(.394f,.582f,.764f))
                roll=.056f+.21f*hit(.372f,.56f,.723f)-.118f*shutter
                yaw=-.247f*hit(.381f,.579f,.83f)
                wink=-shutter
                crook=.72f*hit(.431f,.603f,.77f)
                jaw=.44f*hit(.612f,.695f,.791f)
            }
            k==10 -> {
                // Blue draws both hands in on a shrinking spiral.
                val pull=hold(.16f,.301f,.51f,.61f)
                val swirl=ease(.196f,.64f)
                x=direction*.241f*sin(2f*PI.toFloat()*swirl)*pull
                yaw=direction*(-1.29f*hit(.092f,.324f,.564f)+.312f*hit(.52f,.62f,.758f))
                roll=direction*.127f*pull
                hands(Hands.DRAW,hold(.04f,.131f,.315f,.402f),ease(.096f,.35f))
                hands(Hands.GATHER,hold(.4f,.461f,.59f,.689f),ease(.418f,.575f))
                hands(Hands.CROSS,hit(.69f,.772f,.901f))
                focus=max(focus,.97f*pull)
                crook=.59f*hit(.738f,.819f,.925f)
            }
            k==11 -> {
                // The two real puppets meet at 7.5 s. The fused puppet
                // hovers only during the existing preview, then separates.
                twin=1f-ease(.174f,.50f)
                yaw=-.81f*twin+.245f*hit(.551f,.669f,.77f)
                val charge=hold(.046f,.217f,.38f,.488f)
                hands(Hands.GATHER,charge,ease(.217f,.419f))
                hands(Hands.PARRY,hit(.499f,.546f,.613f))
                hands(Hands.SEAL,hit(.612f,.711f,.778f))
                hands(Hands.CROSS,hit(.796f,.856f,.932f))
                val fusion=hit(.489f,.634f,.791f)
                lift+=.213f*fusion
                press-=.086f*fusion
                focus=max(focus,.93f*max(fusion,charge))
                jaw=.7f*hit(.482f,.513f,.568f)
            }
            k==12 -> {
                hands(Hands.FLOWER,hold(.011f,.118f,.309f,.462f))
                hands(Hands.PARRY,hold(.473f,.575f,.671f,.786f))
                hands(Hands.CRADLE,hit(.78f,.855f,.957f))
                pitch+=.222f*hit(.079f,.229f,.381f)-.13f*hit(.478f,.586f,.708f)
                squint=max(squint,.79f*hit(.11f,.241f,.397f))
                roll=direction*.127f*hit(.672f,.796f,.922f)
                crook=-.84f*hit(.626f,.784f,.91f)
                jaw=.59f*hit(.466f,.556f,.683f)
            }
        }
        // Cosmetic history colours the first glance only. Never overwrite
        // the signature gesture or affect attack RNG and battle timing.
        val glance=hit(.005f,.083f,.16f)
        when(mood){
            1 -> focus=max(focus,.87f*glance)
            -1 -> crook+=.65f*direction*glance
            2 -> {startle=max(startle,.8f*glance);jaw=max(jaw,.65f*glance)}
        }
        if(f.introVariant==2)wink=direction*hit(.045f,.088f,.134f)+wink
        else yaw+=direction*.147f*glance
        if(k!=2 && k!=3 && k!=4)foot=direction*air
        previous=p
    }
}
