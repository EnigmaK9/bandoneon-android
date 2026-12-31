package com.enigmak9.bandoneon

import android.content.res.AssetManager
import org.json.JSONObject

data class ScoreStep(
    val dir: String, // "open" or "close"
    val beats: Double,
    val right: IntArray,
    val left: IntArray,
    val expr: Float,
    val artic: Float,
    val articL: Float,
    val tieRight: Boolean,
    val tieLeft: Boolean,
    val swell: Float, // < 0 if unset
    val tip: String,
)

data class TutorialScore(
    val key: String,
    val title: String,
    val subtitle: String,
    val bpm: Double,
    val timeSig: String,
    val loopStartStep: Int,
    val steps: List<ScoreStep>,
)

object ScoreRepository {
    fun loadAll(assets: AssetManager): Pair<String, List<TutorialScore>> {
        val text = assets.open("scores.json").bufferedReader().use { it.readText() }
        val root = JSONObject(text)
        val defaultKey = root.optString("defaultKey", "amelie_valse")
        val arr = root.getJSONArray("scores")
        val list = ArrayList<TutorialScore>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            val sArr = obj.getJSONArray("steps")
            val steps = ArrayList<ScoreStep>(sArr.length())
            for (j in 0 until sArr.length()) {
                val st = sArr.getJSONObject(j)
                val rArr = st.getJSONArray("right")
                val rInt = IntArray(rArr.length()) { k -> rArr.getInt(k) }
                val lArr = st.getJSONArray("left")
                val lInt = IntArray(lArr.length()) { k -> lArr.getInt(k) }
                steps.add(
                    ScoreStep(
                        dir = st.optString("dir", "open"),
                        beats = st.optDouble("beats", 1.0),
                        right = rInt,
                        left = lInt,
                        expr = st.optDouble("expr", 0.90).toFloat(),
                        artic = st.optDouble("artic", 0.85).toFloat(),
                        articL = st.optDouble("articL", st.optDouble("artic", 0.85)).toFloat(),
                        tieRight = st.optBoolean("tieRight", false),
                        tieLeft = st.optBoolean("tieLeft", false),
                        swell = st.optDouble("swell", -1.0).toFloat(),
                        tip = st.optString("tip", ""),
                    )
                )
            }
            list.add(
                TutorialScore(
                    key = obj.getString("key"),
                    title = obj.getString("title"),
                    subtitle = obj.optString("subtitle", ""),
                    bpm = obj.optDouble("bpm", 120.0),
                    timeSig = obj.optString("timeSig", "4/4"),
                    loopStartStep = obj.optInt("loopStartStep", 0),
                    steps = steps,
                )
            )
        }
        return Pair(defaultKey, list)
    }
}
