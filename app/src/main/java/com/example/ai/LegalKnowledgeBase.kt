package com.example.ai

import android.content.Context
import org.json.JSONObject
import kotlin.math.ln

data class LawEntry(
    val id: String,
    val title: String,
    val content: String,
    val keywords: List<String>
)

data class CaseEntry(
    val id: String,
    val type: String,
    val laws: List<String>,
    val summary: List<String>,
    val keywords: List<String>
)

class LegalKnowledgeBase(context: Context) {

    val laws  = mutableListOf<LawEntry>()
    val cases = mutableListOf<CaseEntry>()

    // TF-IDF: 전체 케이스 중 각 키워드가 등장하는 케이스 수 → IDF 계산
    private val idf: Map<String, Double>

    init {
        val json = context.assets.open("legal_db.json")
            .bufferedReader().use { it.readText() }
        val root = JSONObject(json)

        val lawsArr = root.getJSONArray("laws")
        for (i in 0 until lawsArr.length()) {
            val o = lawsArr.getJSONObject(i)
            laws.add(LawEntry(
                id       = o.getString("id"),
                title    = o.getString("title"),
                content  = o.getString("content"),
                keywords = o.getJSONArray("keywords").let { arr ->
                    (0 until arr.length()).map { arr.getString(it) }
                }
            ))
        }

        val casesArr = root.getJSONArray("cases")
        for (i in 0 until casesArr.length()) {
            val o = casesArr.getJSONObject(i)
            cases.add(CaseEntry(
                id       = o.getString("id"),
                type     = o.optString("type", ""),
                laws     = o.getJSONArray("laws").let { arr ->
                    (0 until arr.length()).map { arr.getString(it) }
                },
                summary  = o.getJSONArray("summary").let { arr ->
                    (0 until arr.length()).map { arr.getString(it) }
                },
                keywords = o.getJSONArray("keywords").let { arr ->
                    (0 until arr.length()).map { arr.getString(it) }
                }
            ))
        }

        // IDF = ln((N + 1) / (df + 1)) + 1  (smoothed)
        val N = cases.size.toDouble()
        val df = mutableMapOf<String, Int>()
        for (case in cases) {
            for (kw in case.keywords.toSet()) {
                df[kw] = (df[kw] ?: 0) + 1
            }
        }
        idf = df.mapValues { (_, freq) -> ln((N + 1.0) / (freq + 1.0)) + 1.0 }
    }

    fun search(clauseText: String): SearchResult {
        // 판례: TF-IDF 스코어링
        val trivialPenalty = mapOf("임대" to 0.2, "임차" to 0.2)

        data class Scored(val case: CaseEntry, val score: Double)

        val matchedCases = cases
            .map { case ->
                val score = case.keywords
                    .filter { clauseText.contains(it) }
                    .sumOf { kw ->
                        val tf = countOccurrences(clauseText, kw).toDouble()
                        val idfVal = idf[kw] ?: 1.0
                        val penalty = trivialPenalty[kw] ?: 1.0
                        tf * idfVal * penalty
                    }
                Scored(case, score)
            }
            .filter { it.score >= 0.5 }
            .sortedByDescending { it.score }
            .map { it.case }
            .take(2)

        // 법령: 키워드 히트 수 기반 (기존 방식 유지, 법령은 적으므로 충분)
        val matchedLaws = laws.filter { law ->
            law.keywords.count { clauseText.contains(it) } >= 1
        }.sortedByDescending { law ->
            law.keywords.count { clauseText.contains(it) }
        }.take(2)

        return SearchResult(matchedLaws, matchedCases)
    }

    private fun countOccurrences(text: String, keyword: String): Int {
        var count = 0
        var idx = 0
        while (true) {
            idx = text.indexOf(keyword, idx)
            if (idx == -1) break
            count++
            idx += keyword.length
        }
        return count
    }
}

data class SearchResult(
    val laws:  List<LawEntry>,
    val cases: List<CaseEntry>
) {
    val isEmpty get() = laws.isEmpty() && cases.isEmpty()

    fun toPromptContext(): String {
        val sb = StringBuilder()
        if (laws.isNotEmpty()) {
            sb.append("[관련 법령]\n")
            laws.forEach { sb.append("• ${it.title}\n") }
        }
        if (cases.isNotEmpty()) {
            sb.append("[관련 판례]\n")
            cases.take(1).forEach { c ->
                val summary = c.summary.firstOrNull()?.take(50) ?: ""
                sb.append("• ${c.id}: $summary\n")
            }
        }
        return sb.toString().trim()
    }
}
