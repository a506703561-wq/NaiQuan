package dev.naiquan.data

/** An entire run stays together, even when only one of its numbers sets a record. */
data class RunRecord(val centis:Int, val score:Int, val won:Boolean)

data class LevelRecords(val fastest:RunRecord?=null, val best:RunRecord?=null) {
    internal fun including(run:RunRecord):LevelRecords {
        val faster=run.won && (fastest==null || run.centis<fastest.centis)
        val higher=best==null || run.score>best.score
        return LevelRecords(if(faster)run else fastest,if(higher)run else best)
    }
}

data class RecordComparison(val previous:LevelRecords, val current:LevelRecords) {
    val newFastest get()=current.fastest!=previous.fastest
    val newBest get()=current.best!=previous.best
}
