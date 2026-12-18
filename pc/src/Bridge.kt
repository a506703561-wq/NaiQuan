package dev.naiquan

import java.io.File
import java.io.PrintWriter
import java.util.Locale

private fun StringBuilder.quote(s:String) {
    append('"')
    for (ch in s) when (ch) {
        '"' -> append("\\\"")
        '\\' -> append("\\\\")
        '\r' -> append("\\r")
        '\n' -> append("\\n")
        '\t' -> append("\\t")
        else -> if (ch >= ' ') append(ch)
    }
    append('"')
}

private fun StringBuilder.json(value:Any?) {
    when(value) {
        null -> append("null")
        is Boolean, is Int, is Long -> append(value)
        is Number -> if (value.toDouble().isFinite()) append(value) else append("null")
        is Map<*,*> -> {
            append('{')
            var comma = false
            for ((k,v) in value) {
                if (comma) append(',')
                quote(k.toString()); append(':'); json(v)
                comma = true
            }
            append('}')
        }
        is Iterable<*> -> {
            append('[')
            var comma = false
            for (v in value) {
                if (comma) append(',')
                json(v)
                comma = true
            }
            append(']')
        }
        is Array<*> -> json(value.asList())
        is IntArray -> json(value.asList())
        is Enum<*> -> quote(value.name)
        else -> quote(value.toString())
    }
}

// One local, ordered request stream. Disk is touched only by profile checkpoints.
fun main(args:Array<String>) {
    Locale.setDefault(Locale.ROOT)
    val game=Game(File(args.single()))
    val input=System.`in`.bufferedReader(Charsets.UTF_8)
    val output=PrintWriter(System.out.bufferedWriter(Charsets.UTF_8), true)
    val buffer=StringBuilder(8000)
    try {
        while(true) {
            val line=input.readLine() ?: break
            val fields=line.split('\t')
            when(fields.first()) {
                "close" -> break
                "a" -> game.act(fields[1])
                "t" -> game.step(fields[1].toFloat().coerceIn(.0001f,.10f),fields[2],fields[3],fields.drop(4))
                "s" -> Unit
                else -> error("Unknown input")
            }
            buffer.setLength(0)
            buffer.json(game.state())
            output.println(buffer)
            if(output.checkError()) break
        }
    } finally { game.close() }
}
