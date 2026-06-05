package com.example.ai

data class AnalysisResult(
    val analysis:    String,  // [분석]
    val basis:       String,  // [근거]
    val verdict:     String,  // "부당" | "주의" | "유효" | ""
    val suggestion:  String,  // [수정 제안]
    val rawText:     String
)

object RiskAnalyzer {

    private val sectionPattern = Regex(
        "\\[(분석|근거|판단|수정\\s*제안)\\]\\s*"
    )

    fun parse(llmOutput: String): AnalysisResult {
        val sections = mutableMapOf<String, String>()
        val matches  = sectionPattern.findAll(llmOutput).toList()

        for (i in matches.indices) {
            val key   = matches[i].groupValues[1].replace("\\s".toRegex(), "")
            val start = matches[i].range.last + 1
            val end   = if (i + 1 < matches.size) matches[i + 1].range.first else llmOutput.length
            sections[key] = llmOutput.substring(start, end).trim()
        }

        val rawVerdict = sections["판단"] ?: ""
        val verdict = when {
            rawVerdict.contains("부당") -> "부당"
            rawVerdict.contains("주의") -> "주의"
            rawVerdict.contains("유효") -> "유효"
            // 섹션 없을 때 전체 텍스트에서 탐색
            llmOutput.contains("부당") -> "부당"
            llmOutput.contains("주의") -> "주의"
            llmOutput.contains("유효") -> "유효"
            else -> ""
        }

        return AnalysisResult(
            analysis   = sections["분석"] ?: "",
            basis      = sections["근거"] ?: "",
            verdict    = verdict,
            suggestion = sections["수정제안"] ?: "",
            rawText    = llmOutput
        )
    }

    fun verdictColor(verdict: String): Int = when (verdict) {
        "부당" -> 0xFFF85149.toInt()
        "주의" -> 0xFFF0883E.toInt()
        "유효" -> 0xFF3FB950.toInt()
        else   -> 0xFF8B949E.toInt()
    }
}
