package dev.naiquan

enum class Stat(val title:String) {
    HIT("有效命中"), HEAD("命中脸颊"), BELLY("命中肚皮"), FOCUS("命中弱点"),
    CRIT("打出暴击"), HEAVY("重击"), CHARGE("蓄力命中"), COMBO("完成组合技"),
    LAUNCH("击飞"), GUARD("成功格挡"), PARRY("完美格挡"), DODGE("成功闪避"),
    EVADE("完美闪避"), INTERRUPT("抢攻打断"), RETURN("击中反击破绽"), BREAK("击碎护甲"),
    HUG_DODGE("完美闪避合抱"), HUG_GUARD("完美格挡合抱"), DOMAIN("重拳破域"),
    FAST("限时获胜"), SCORE("技巧分"), NONE("")
}
data class Goal(val stat: Stat, val count: Int = 1) {
    val label: String get() = when(stat) {
        Stat.FAST -> "${count} 秒内获胜"
        Stat.SCORE -> "终结前技巧分达 $count"
        Stat.NONE -> ""
        else -> "${stat.title} $count 次"
    }

    // The tiebreak may start before the round clock runs out. Use elapsed ring
    // time at the same precision shown in the records and pause panels.
    internal fun withinTime(elapsedCentis:Int) = elapsedCentis in 0..(count*100)

    /** This attempt only. After the verdict, value is the frozen challenge count. */
    internal fun progress(value:Int, elapsedCentis:Int, resolved:Boolean, won:Boolean):String {
        if(stat==Stat.NONE)return ""
        if(stat==Stat.FAST){
            if(!withinTime(elapsedCentis))return "☆ $count 秒限时已过"
            if(resolved)return if(won)"★ $label" else "☆ $count 秒内未取胜"
            val left=count*100-elapsedCentis
            return "☆ 限时获胜还剩 ${left/100}.${(left%100).toString().padStart(2,'0')} 秒"
        }
        val star=if(value>=count)"★" else "☆"
        val name=if(stat==Stat.SCORE && resolved)"胜负确定时技巧分" else stat.title
        val shown=if(stat==Stat.SCORE)value else value.coerceAtMost(count)
        return "$star $name  $shown/$count"
    }
}
data class Bout(val id:Int, val form:Int, val name:String, val scene:String, val base:Part, val armor:Int,
                val a:Goal, val b:Goal) {
    val elite = id in listOf(5,7,9,11,14,15,16,17,18)
    val intro = when { id >= 21 -> 15f; id >= 19 -> 10f; elite -> 7f; else -> 5f }
    val tier = when(id) { in 0..4 -> 0; in 5..12 -> 1; in 13..18 -> 2; in 19..21 -> 3; else -> 4 }
    val duration = when(tier) { 0 -> 60f; 1 -> 90f; 2 -> 120f; else -> 180f }
    val window = when(tier) { 0 -> 1.2f; 1 -> 1f; 2 -> .8f; 3 -> .65f; else -> .55f }
    val health = when(id) { 0 -> 100; 19 -> 510; 20 -> 560; 21 -> 820; 22 -> 920; else -> 92 + id * 18 }

    /** Prefer a missing challenge. An earlier attempt may already have earned the other one. */
    internal fun guideFor(earned:Int,readRings:Boolean=true):String {
        val goal=when {
            form==12 && earned and 4==0 -> b
            earned and 2==0 -> a
            earned and 4==0 -> b
            else -> null
        }
        if(readRings)ringGuide(goal?.stat)?.let{return it}
        return when(goal?.stat){
            Stat.FOCUS -> "打脸颊的菱形或反击金圈，两处都算命中弱点。"
            Stat.CRIT -> "重拳打露出的菱形，或用普通拳打金圈，都能暴击。"
            Stat.HEAVY -> "按住左键右拖或右键左拖，满 0.18 秒松开。原地按满 0.3 秒也算重击。"
            Stat.COMBO -> "点左键打肚皮，再瞄准胸口按住右键向上拖，松开打上勾拳。"
            Stat.LAUNCH -> if(armor>0) "先打碎${base.label}护甲，再用重拳打露出的弱点。"
                else "用重拳打${base.label}的菱形。触发追打时，完成追打再击飞。"
            Stat.EVADE -> "防守条进入金段再侧闪，随即打反击金圈。"
            Stat.INTERRUPT -> "奶蛙出招时，赶在来拳落下前打金圈。遇到霸体看破解提示。"
            Stat.RETURN -> "完美闪避后，立即打新出现的反击金圈。"
            Stat.BREAK -> "瞄准${base.label}护甲。普通拳削 1 点，重拳削 2 点，蓄力拳削 3 点。"
            Stat.HUG_DODGE -> "合抱时等防守条进入金段再按 S，躲开后打肚皮。"
            Stat.DOMAIN -> "奶蛙剩四分之一血量时展开领域。攒满 6 点，3 秒内重拳破域。"
            Stat.FAST -> "按擂台时间计，含加时。抓住反击金圈，用重拳尽快取胜。"
            Stat.SCORE -> "完美闪避加 20 分。终结连打不影响星级。"
            else -> when {
                id==21 -> "进入领域后攒满 6 点，3 秒内重拳破域。"
                form==12 -> "合抱时按 S 下闪，再打肚皮。"
                armor>0 -> "先打${base.label}护甲。打碎后用重拳命中弱点。"
                else -> "菱形标出固定弱点，金圈标出破绽。重拳打露出的弱点。"
            }
        }
    }

    /** In the color mode a successful defense is specific to the shown ring.
     * The counters and the two red-circle flurries keep their own rules. */
    private fun ringGuide(stat:Stat?):String?=when(stat){
        Stat.EVADE -> "黄圈最后 0.3 秒按 S 下闪或 A/D 侧闪，保持到两圈合拢。"
        Stat.INTERRUPT -> "红圈一出现就直接打中标记部位，普通拳也能打断。"
        Stat.RETURN -> "黄圈最后 0.3 秒闪避，躲过后立即打反击金圈。"
        Stat.HUG_DODGE -> "合抱出现黄圈，最后 0.3 秒按 S 下闪，保持到两圈合拢。"
        Stat.DOMAIN -> "剩四分之一血量时进入领域。按圈攒满 6 点，3 秒内重拳破域。"
        Stat.SCORE -> "红圈最后 0.3 秒打断额外加 10 分。终结连打不补星。"
        null,Stat.NONE -> when{
            id==21 -> "领域内也按圈提示应对。攒满 6 点，3 秒内重拳破域。"
            form==12 -> "合抱出现黄圈时按 S 下闪，再反击肚皮。"
            armor>0 -> null
            else -> "红圈直接打，黄圈按提示闪避。反击时打金圈。"
        }
        else -> null
    }
}
object Campaign {
    private val none = Goal(Stat.NONE)
    // Stable IDs also identify armour models, choreography and the expedition
    // opponent pool. Rows without goals are never selectable campaign stages.
    val levels = listOf(
        Bout(0,1,"陪练奶蛙","晨光训练馆",Part.BELLY,0,none,none),
        Bout(1,1,"本体奶蛙","黑金拳馆",Part.BELLY,0,none,none),
        Bout(2,2,"蛋形奶蛙","镜面浅湖",Part.HEAD,0,none,none),
        Bout(3,5,"比心奶蛙","心形霓虹街",Part.CHEST,0,none,none),
        Bout(4,3,"盘卷奶蛙","钟楼机房",Part.LEFT,0,none,none),
        Bout(5,1,"本体奶蛙","山巅练武场",Part.BELLY,3,Goal(Stat.BREAK),Goal(Stat.COMBO)),
        Bout(6,4,"四足奶蛙","雨夜巷口",Part.HEAD,0,none,none),
        Bout(7,2,"蛋形奶蛙","发光弹珠台",Part.RIGHT,3,Goal(Stat.LAUNCH,2),Goal(Stat.INTERRUPT,2)),
        Bout(8,9,"温柔奶蛙","粉色照相馆",Part.LEFT,0,none,none),
        Bout(9,5,"比心奶蛙","镜面舞厅",Part.CHEST,3,Goal(Stat.CRIT,2),Goal(Stat.HEAVY,3)),
        Bout(10,8,"天使奶蛙","云上礼堂",Part.HEAD,0,none,none),
        Bout(11,3,"盘卷奶蛙","螺旋高塔",Part.LEFT,4,Goal(Stat.BREAK),Goal(Stat.EVADE,2)),
        Bout(12,7,"奶龙模式","日食广场",Part.BELLY,0,none,none),
        Bout(13,12,"慈爱奶蛙","向日葵花田",Part.BELLY,0,none,none),
        Bout(14,4,"四足奶蛙","高架桥下",Part.HEAD,4,Goal(Stat.INTERRUPT,3),Goal(Stat.LAUNCH,3)),
        Bout(15,9,"温柔奶蛙","悬浮相册",Part.RIGHT,4,Goal(Stat.RETURN,3),Goal(Stat.FAST,85)),
        Bout(16,8,"天使奶蛙","暴风云海",Part.HEAD,5,Goal(Stat.FOCUS,4),Goal(Stat.SCORE,390)),
        Bout(17,12,"慈爱奶蛙","暴雨温室",Part.BELLY,4,Goal(Stat.BREAK),Goal(Stat.HUG_DODGE,2)),
        Bout(18,7,"奶龙模式","黄金竞技场",Part.BELLY,5,Goal(Stat.LAUNCH,4),Goal(Stat.INTERRUPT,4)),
        Bout(19,6,"反转·赫","赤红石阵",Part.LEFT,3,Goal(Stat.INTERRUPT,4),Goal(Stat.FAST,105)),
        Bout(20,10,"顺转·苍","深蓝漩涡",Part.RIGHT,3,Goal(Stat.EVADE,3),Goal(Stat.RETURN,4)),
        Bout(21,11,"虚式·茈","双星交汇",Part.BELLY,0,Goal(Stat.DOMAIN),Goal(Stat.SCORE,680)),
        Bout(22,1,"觉醒奶蛙","终极擂台",Part.BELLY,0,none,none)
    )
    operator fun get(level:Int) = levels[level]

    /** Ordered playable route. Only these IDs count towards stars or unlocks. */
    val mainIds = levels.filter { it.a.stat != Stat.NONE }.map { it.id }
    val totalStars = mainIds.size * 3
    const val crownStars = 27
    const val helperStars = 21

    private val byForm = mainIds.associateBy { levels[it].form }
    fun mainId(id:Int):Int = when (id) {
        0,22 -> id
        else -> levels.getOrNull(id)?.let { byForm[it.form] } ?: mainIds.first()
    }
    fun number(id:Int):Int = if (id==22) mainIds.size+1 else mainIds.indexOf(mainId(id))+1
    fun next(id:Int):Int = if (id==22) 22 else mainIds.getOrElse(number(id)) { mainIds.last() }
    fun previous(id:Int):Int = mainIds.getOrElse(number(id)-2) { mainIds.first() }
}
