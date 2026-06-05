package com.example.ai

import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class ArticleEditAdapter : RecyclerView.Adapter<ArticleEditAdapter.ViewHolder>() {

    private val articles = mutableListOf<String>()

    fun setArticles(list: List<String>) {
        articles.clear()
        articles.addAll(list)
        notifyDataSetChanged()
    }

    fun addArticle(text: String = "") {
        articles.add(text)
        notifyItemInserted(articles.lastIndex)
    }

    fun getArticles(): List<String> = articles.filter { it.isNotBlank() }

    // ── ViewHolder ────────────────────────────────────────────────

    inner class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvNum:    TextView = view.findViewById(R.id.tvArticleNum)
        val etText:  EditText = view.findViewById(R.id.etArticleText)
        val btnDelete: TextView = view.findViewById(R.id.btnDeleteArticle)
        var watcher: TextWatcher? = null
    }

    override fun getItemCount() = articles.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_article_edit, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        // 이전 watcher 제거 (뷰 재활용 시 중복 방지)
        holder.watcher?.let { holder.etText.removeTextChangedListener(it) }

        holder.tvNum.text  = "조항 ${position + 1}"
        holder.etText.setText(articles[position])
        // 커서를 텍스트 끝으로
        holder.etText.setSelection(holder.etText.text.length)

        // 입력 변경 시 articles 리스트 즉시 반영
        val watcher = object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                @Suppress("DEPRECATION")
                val pos = holder.adapterPosition
                if (pos != RecyclerView.NO_POSITION && pos < articles.size) {
                    articles[pos] = s?.toString() ?: ""
                }
            }
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        }
        holder.watcher = watcher
        holder.etText.addTextChangedListener(watcher)

        // 삭제
        holder.btnDelete.setOnClickListener {
            @Suppress("DEPRECATION")
            val pos = holder.adapterPosition
            if (pos != RecyclerView.NO_POSITION && pos < articles.size) {
                articles.removeAt(pos)
                notifyItemRemoved(pos)
                notifyItemRangeChanged(pos, articles.size - pos)
            }
        }
    }
}
