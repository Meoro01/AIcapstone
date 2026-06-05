package com.example.ai

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.text.method.ScrollingMovementMethod
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView

data class ClauseResult(
    val index:        Int,
    val clauseText:   String,
    val refHeader:    String        = "",
    val analysisText: String        = "",
    val verdict:      String        = "",   // "부당" | "주의" | "유효" | ""
    val analysis:     String        = "",   // [분석] 섹션
    val basis:        String        = "",   // [근거] 섹션
    val suggestion:   String        = "",   // [수정 제안] 섹션
    val isLoading:    Boolean       = true,
    val searchResult: SearchResult? = null
)

class ClausePagerAdapter : RecyclerView.Adapter<ClausePagerAdapter.ViewHolder>() {

    private val allItems     = mutableListOf<ClauseResult>()
    private val displayItems = mutableListOf<ClauseResult>()
    private var activeFilter = ""   // "" = 전체

    // ── 데이터 조작 ───────────────────────────────────────────────

    fun setItems(list: List<ClauseResult>) {
        allItems.clear()
        allItems.addAll(list)
        applyFilter()
    }

    fun updateItem(index: Int, result: ClauseResult) {
        val pos = allItems.indexOfFirst { it.index == index }
        if (pos >= 0) {
            allItems[pos] = result
            applyFilter()
        }
    }

    fun getItem(index: Int): ClauseResult? = allItems.getOrNull(index)

    /** displayItems 내에서 해당 articleIndex 의 위치 반환 (없으면 -1) */
    fun positionOf(articleIndex: Int): Int = displayItems.indexOfFirst { it.index == articleIndex }

    /** 판단별 완료된 항목 수 */
    fun getVerdictCount(verdict: String): Int =
        allItems.count { !it.isLoading && it.verdict == verdict }

    fun filterByVerdict(verdict: String) {
        activeFilter = verdict
        applyFilter()
    }

    private fun applyFilter() {
        val source = if (activeFilter.isEmpty()) allItems
                     else allItems.filter { !it.isLoading && it.verdict == activeFilter }
        val newList = source.sortedWith(compareBy(
            { if (it.isLoading) 1 else 0 },
            { VERDICT_ORDER[it.verdict] ?: 3 },
            { it.index }
        ))
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize() = displayItems.size
            override fun getNewListSize() = newList.size
            override fun areItemsTheSame(oldPos: Int, newPos: Int) =
                displayItems[oldPos].index == newList[newPos].index
            override fun areContentsTheSame(oldPos: Int, newPos: Int) =
                displayItems[oldPos] == newList[newPos]
        })
        displayItems.clear()
        displayItems.addAll(newList)
        diff.dispatchUpdatesTo(this)
    }

    fun getAllItems(): List<ClauseResult> = allItems.toList()

    companion object {
        private val VERDICT_ORDER = mapOf("부당" to 0, "주의" to 1, "유효" to 2)
    }

    override fun getItemCount() = displayItems.size

    // ── ViewHolder ────────────────────────────────────────────────

    inner class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvVerdictBadge:    TextView     = view.findViewById(R.id.tvVerdictBadge)
        val tvClauseTitle:     TextView     = view.findViewById(R.id.tvClauseTitle)
        val tvClauseText:      TextView     = view.findViewById(R.id.tvClauseText)
        val layoutLoading:     LinearLayout = view.findViewById(R.id.layoutLoading)
        val layoutAnalysis:    LinearLayout = view.findViewById(R.id.layoutAnalysis)
        val tvAnalysisSection: TextView     = view.findViewById(R.id.tvAnalysisSection)
        val tvBasisSection:    TextView     = view.findViewById(R.id.tvBasisSection)
        val tvVerdictSection:  TextView     = view.findViewById(R.id.tvVerdictSection)
        val layoutSuggestion:  LinearLayout = view.findViewById(R.id.layoutSuggestion)
        val tvSuggestionSection: TextView   = view.findViewById(R.id.tvSuggestionSection)
        val btnCopySuggestion: TextView     = view.findViewById(R.id.btnCopySuggestion)
        val tvCaseBadge:       TextView     = view.findViewById(R.id.tvCaseBadge)
        val badgeBg = GradientDrawable().apply { cornerRadius = 24f }
        init { tvVerdictBadge.background = badgeBg }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.page_clause, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = displayItems[position]

        // 조항 제목: 첫 줄 (25자 제한)
        val firstLine = item.clauseText.lines().firstOrNull()?.trim() ?: ""
        holder.tvClauseTitle.text = if (firstLine.length > 25) firstLine.take(25) + "…" else firstLine

        // 조항 원문 미리보기
        holder.tvClauseText.text = item.clauseText

        // 판단 배지
        if (item.verdict.isNotEmpty()) {
            val label = when (item.verdict) {
                "부당" -> "⛔ 부당"
                "주의" -> "⚠️ 주의"
                "유효" -> "✅ 유효"
                else   -> item.verdict
            }
            holder.tvVerdictBadge.text = label
            holder.badgeBg.setColor(RiskAnalyzer.verdictColor(item.verdict))
            holder.tvVerdictBadge.visibility = View.VISIBLE
        } else {
            holder.tvVerdictBadge.visibility = View.GONE
        }

        // 로딩 중 vs 결과
        if (item.isLoading) {
            holder.layoutLoading.visibility  = View.VISIBLE
            holder.layoutAnalysis.visibility = View.GONE
        } else {
            holder.layoutLoading.visibility  = View.GONE
            holder.layoutAnalysis.visibility = View.VISIBLE

            setSection(holder.tvAnalysisSection, "[분석]", item.analysis)
            setSection(holder.tvBasisSection,    "[근거]", item.basis)
            setSection(holder.tvVerdictSection,  "[판단]", item.verdict)

            // 수정 제안
            if (item.suggestion.isNotEmpty()) {
                holder.tvSuggestionSection.text = "💡 수정 제안: ${item.suggestion}"
                holder.layoutSuggestion.visibility = View.VISIBLE
                holder.btnCopySuggestion.setOnClickListener {
                    val cm = it.context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("수정 제안", item.suggestion))
                    Toast.makeText(it.context, "수정 제안이 클립보드에 복사됐습니다", Toast.LENGTH_SHORT).show()
                }
            } else {
                holder.layoutSuggestion.visibility = View.GONE
                holder.btnCopySuggestion.setOnClickListener(null)
            }

            // 판례 번호 배지
            val caseId = item.searchResult?.cases?.firstOrNull()?.id ?: ""
            if (caseId.isNotEmpty()) {
                holder.tvCaseBadge.text = caseId
                holder.tvCaseBadge.visibility = View.VISIBLE
                holder.tvCaseBadge.setOnClickListener {
                    item.searchResult?.let { sr -> showDetailDialog(holder, sr) }
                }
            } else {
                holder.tvCaseBadge.visibility = View.GONE
                holder.tvCaseBadge.setOnClickListener(null)
            }
        }
    }

    private fun setSection(tv: TextView, label: String, content: String) {
        if (content.isNotEmpty()) {
            tv.text = "$label $content"
            tv.visibility = View.VISIBLE
        } else {
            tv.visibility = View.GONE
        }
    }

    // ── 판례 상세 다이얼로그 ──────────────────────────────────────

    private fun showDetailDialog(holder: ViewHolder, sr: SearchResult) {
        val ctx = holder.itemView.context

        val body = buildString {
            sr.laws.forEach { law ->
                append("📚 ${law.title}\n\n${law.content}\n\n${"─".repeat(30)}\n\n")
            }
            sr.cases.forEach { c ->
                append("⚖️ ${c.id}  (${c.type})\n\n")
                if (c.laws.isNotEmpty()) append("관련 법령: ${c.laws.joinToString(", ")}\n\n")
                c.summary.forEach { s -> append("• $s\n\n") }
                append("${"─".repeat(30)}\n\n")
            }
        }.trimEnd()

        val tv = TextView(ctx).apply {
            text           = body
            textSize       = 13f
            setPadding(48, 32, 48, 16)
            setTextColor(0xFF212121.toInt())
            movementMethod = ScrollingMovementMethod()
        }

        val dialog = AlertDialog.Builder(ctx)
            .setTitle("법령 · 판례 상세")
            .setView(tv)
            .setPositiveButton("닫기", null)

        if (sr.laws.isNotEmpty()) {
            val lawName = sr.laws.first().title.let { t ->
                val idx = t.indexOf("제"); if (idx > 0) t.substring(0, idx).trim() else t
            }
            dialog.setNeutralButton("🔗 법령 전체 보기") { _, _ ->
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.law.go.kr/법령/$lawName")))
            }
        }

        dialog.show()
    }
}
