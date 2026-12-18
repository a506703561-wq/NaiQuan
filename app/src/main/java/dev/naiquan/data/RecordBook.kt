package dev.naiquan.data

import android.content.Context
import android.content.SharedPreferences
import dev.naiquan.ArenaChoice
import dev.naiquan.Campaign
import dev.naiquan.Fight
import dev.naiquan.FinalRoute
import dev.naiquan.Mode
import java.lang.ref.WeakReference

class RecordBook(ctx:Context): SoundSettingsRepository {
    private val db=ctx.getSharedPreferences("naibox-v1",Context.MODE_PRIVATE)
    // Slot zero is empty. Legacy global totals cannot identify a particular run.
    private val levels=Array(23){id->
        if(id==0)LevelRecords() else LevelRecords(
            readRun("fastest_$id")?.takeIf{it.won},readRun("best_$id")
        )
    }
    private var lastBout:WeakReference<Fight>?=null
    private var lastComparison:RecordComparison?=null

    fun records(level:Int):LevelRecords=levels.getOrNull(level)?:levels[0]
    fun comparison(f:Fight):RecordComparison?=if(lastBout?.get()===f)lastComparison else null

    private fun readRun(key:String):RunRecord? {
        val centis=db.getInt("${key}_cs",-1)
        if(centis<0)return null
        val score=db.getInt("${key}_score",-1)
        if(score<0 || !db.contains("${key}_won"))return null
        return RunRecord(centis,score,db.getBoolean("${key}_won",false))
    }
    private fun SharedPreferences.Editor.putRun(key:String,run:RunRecord?){
        if(run==null)return
        putInt("${key}_cs",run.centis).putInt("${key}_score",run.score).putBoolean("${key}_won",run.won)
    }
    // Always compare against the pre-bout snapshot. A KO bonus can improve the
    // score attached to this run's fastest time without replacing an earlier tie.
    private fun updateRecords(f:Fight,before:LevelRecords?):Int? {
        lastComparison=before?.let{RecordComparison(it,it.including(RunRecord(f.clearCentis,f.score,f.won)))}
        val after=lastComparison?.current ?: return null
        if(after==levels[f.level])return null
        levels[f.level]=after
        return f.level
    }
    // Keep the old save as a read-only fallback. The first normal save writes
    // all 12 new masks together, so relaunching never counts a legacy star twice.
    private val legacyMedals=IntArray(22){ id ->
        if(id==0)0 else db.getInt("m$id",0).takeIf{it in 0..7} ?: 0
    }
    private val legacyStars=legacyMedals.sumOf{it.countOneBits()}
    val medals=FinalRoute.mergeLegacy(legacyMedals).apply {
        for(id in Campaign.mainIds) this[id]=db.getInt("tour_m$id",this[id]).takeIf{it in 0..7} ?: this[id]
    }
    val habits=IntArray(16){db.getInt("h$it",0)}
    // Training changes habits, never medals. Persist once when leaving a bout.
    private val savedHabits=habits.copyOf()
    fun flushHabits(){
        if(habits.contentEquals(savedHabits))return
        val edit=db.edit()
        habits.forEachIndexed{i,n->if(n!=savedHabits[i])edit.putInt("h$i",n)}
        edit.apply()
        habits.copyInto(savedHabits)
    }
    val stars get()=FinalRoute.stars(medals)
    val last get()=FinalRoute.firstUncleared(medals)
    // Unlocks earned on the longer route survive consolidation of duplicate slots.
    val iceUnlocked get()=legacyStars>=6 || stars>=6
    val medalUnlocked get()=legacyStars>=12 || stars>=12
    val purpleUnlocked get()=legacyStars>=18 || stars>=18
    val heartUnlocked get()=legacyStars>=30 || stars>=30
    val helperUnlocked get()=legacyStars>=36 || stars>=Campaign.helperStars
    val crownUnlocked get()=legacyStars>=48 || stars>=Campaign.crownStars
    var won=db.getInt("won",0)
    var played=db.getInt("played",0)
    var record=db.getInt("record",0)
    var high=db.getInt("high",0)
    var totalHits=db.getInt("hits",0)
    var tutorial=db.getBoolean("taught",false)
    var vr=db.getBoolean("full_arena",false)
    var arenaStyle=db.getInt("arena_style",0).coerceIn(ArenaChoice.labels.indices)
    var focus=db.getInt("punch_focus",0).takeIf{it in 0..3} ?: 0
    var learned=db.getInt("drills_cleared",0)
    var skipped=db.getInt("drills_skipped",0)
    var awoken=db.getBoolean("open",false)
    var revealed=db.getBoolean("reveal",false)
    var glove=db.getInt("glove",0).coerceIn(0,3)
    override var music=db.getBoolean("music",true)
    override var sounds=db.getBoolean("sounds",true)
    var haptics=db.getBoolean("controller_haptics",true)
    var readRings=db.getBoolean("three_color_rings",true)
    override var voice=db.getBoolean("voice",true)
    var immersive=db.getBoolean("immersive",true)
    var helper=db.getBoolean("helper",false)
    var pending=db.getBoolean("ending",false)
    var closingScore=db.getString("closing_score","").orEmpty()
        private set
    var lastLevel=db.getInt("last",Campaign.mainIds.first())
    var previous=db.getBoolean("previous",false)
    private val outcomes=IntArray(23){db.getInt("result_$it",0)}
    fun outcome(id:Int):Boolean?=when(outcomes.getOrNull(id)){
        1->true
        -1->false
        else->if(played>0 && id==lastLevel)previous else null
    }
    var adornment=db.getInt("adornment",0).coerceIn(0,2)
    var displayCup=db.getBoolean("display_cup",true)
    var lobbyEgg=db.getBoolean("lobby_egg",false)
    var firstPerfect=db.getBoolean("perfect_award",false)
    var firstFlurry=db.getBoolean("flurry_award",false)
    val honoursCount get()=(if(won>0)1 else 0)+(if(firstPerfect)1 else 0)+
        (if(firstFlurry)1 else 0)+(if(record>=3)1 else 0)+(if(stars>=Campaign.totalStars)1 else 0)+
        (if(awoken)1 else 0)+(if(lobbyEgg)1 else 0)
    fun save()=persist(null)
    private fun persist(changedLevel:Int?) {
        val e=db.edit().putInt("won",won).putInt("played",played).putInt("record",record)
            .putInt("high",high).putInt("glove",glove).putInt("hits",totalHits)
            .putBoolean("taught",tutorial).putBoolean("open",awoken).putBoolean("reveal",revealed)
            .putBoolean("full_arena",vr).putInt("arena_style",arenaStyle).putInt("punch_focus",focus)
            .putInt("drills_cleared",learned).putInt("drills_skipped",skipped)
            .putBoolean("music",music).putBoolean("sounds",sounds).putBoolean("voice",voice)
            .putBoolean("controller_haptics",haptics)
            .putBoolean("three_color_rings",readRings)
            .putBoolean("immersive",immersive).putBoolean("helper",helper).putBoolean("ending",pending)
            .putInt("last",lastLevel).putBoolean("previous",previous)
            .putInt("adornment",adornment).putBoolean("display_cup",displayCup)
            .putBoolean("lobby_egg",lobbyEgg).putBoolean("perfect_award",firstPerfect)
            .putBoolean("flurry_award",firstFlurry)
            .putString("closing_score",closingScore)
        if(lastLevel in 1..22 && outcomes[lastLevel]!=0)e.putInt("result_$lastLevel",outcomes[lastLevel])
        if(changedLevel!=null){
            val row=levels[changedLevel]
            e.putRun("fastest_$changedLevel",row.fastest)
            e.putRun("best_$changedLevel",row.best)
        }
        for(id in Campaign.mainIds)e.putInt("tour_m$id",medals[id])
        habits.forEachIndexed{i,v->e.putInt("h$i",v)}
        e.apply()
        habits.copyInto(savedHabits)
    }
    fun result(f:Fight,mode:Mode,streak:Int){
        if(!f.resolved || f.training || mode==Mode.TRAIN)return
        if(lastBout?.get()===f){updateScore(f);return}
        lastBout=WeakReference(f)
        val campaign=mode==Mode.TOUR && f.freeBoss==null && f.level in Campaign.mainIds
        val ranked=campaign || mode==Mode.SECRET && f.level==22
        val changedLevel=updateRecords(f,if(ranked)levels[f.level] else null)
        if(mode==Mode.LESSON){tutorial=true;save();return}
        if(campaign)medals[f.level]=medals[f.level] or f.stars
        played++;if(f.won)won++
        record=maxOf(record,streak);high=maxOf(high,f.score);totalHits+=f.hits
        // Boss rematches still count in overall statistics. Their level only
        // identifies a base body, never the ordinary opponent's previous result.
        if(f.freeBoss==null){
            lastLevel=f.level;previous=f.won
            if(f.level in 1..22)outcomes[f.level]=if(f.won)1 else -1
        }
        firstPerfect=firstPerfect || f.earnedPerfect
        firstFlurry=firstFlurry || f.allRings
        if(FinalRoute.ending(mode==Mode.SECRET,f.won,awoken)){
            pending=true
            closingScore=scoreText(f)
        }
        persist(changedLevel)
    }
    private fun scoreText(f:Fight)="${f.score}     VS     ${f.enemyScore}"
    // Called only at a phase boundary or on leaving play. Never tally a bout twice.
    fun updateScore(f:Fight){
        if(lastBout?.get()!==f || f.training || f.level==0)return
        val changedLevel=updateRecords(f,lastComparison?.previous)
        val finalScore=if(pending && f.level==22)scoreText(f) else closingScore
        val newFlurry=!firstFlurry && f.allRings
        if(changedLevel==null && f.score<=high && finalScore==closingScore && !newFlurry)return
        if(newFlurry)firstFlurry=true
        high=maxOf(high,f.score)
        closingScore=finalScore
        persist(changedLevel)
    }
}
