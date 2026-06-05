package com.example.ai

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.Typeface
import android.media.ExifInterface
import android.net.Uri
import android.os.Bundle
import android.text.method.ScrollingMovementMethod
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.concurrent.thread

// ── 페이지 데이터 (다중 촬영용) ──────────────────────────────────
data class PageData(
    val bitmap: Bitmap,
    val ocrText: String,
    val blockRanges: List<Triple<Int, Int, RectF>>   // (textStart, textEnd, bitmapRect)
)

class MainActivity : AppCompatActivity() {

    // ── 카메라 화면 ───────────────────────────────────────────────
    private lateinit var layoutCamera:      LinearLayout
    private lateinit var previewView:       PreviewView
    private lateinit var cameraGuideView:   CameraGuideView
    private lateinit var btnCapture:        Button
    private lateinit var btnGallery:        Button
    private lateinit var btnAnalyzeText:    Button
    private lateinit var tvStatus:          TextView
    private lateinit var etManualInput:     EditText
    private lateinit var tvToggleManual:    TextView
    private lateinit var scrollThumbnails:  View
    private lateinit var layoutThumbnails:  LinearLayout
    private lateinit var scrollCameraPanel: ScrollView

    // ── 이미지 오버레이 화면 ──────────────────────────────────────
    private lateinit var layoutImageOverlay: LinearLayout
    private lateinit var contractImageView:  ContractImageView
    private lateinit var tvImageStatus:      TextView
    private lateinit var btnBackFromImage:   Button
    private lateinit var btnEditText:        Button
    private lateinit var btnShareImage:      Button
    private lateinit var btnViewList:        Button
    private lateinit var progressBarImage:   ProgressBar

    // ── 조항 검토 화면 ───────────────────────────────────────────
    private lateinit var layoutReview:      LinearLayout
    private lateinit var tvReviewTitle:     TextView
    private lateinit var btnBackFromReview: Button
    private lateinit var btnStartAnalysis:  Button
    private lateinit var btnAddArticle:     Button
    private lateinit var recyclerReview:    RecyclerView
    private lateinit var articleEditAdapter: ArticleEditAdapter

    // ── 결과 목록 화면 ────────────────────────────────────────────
    private lateinit var layoutResult:     LinearLayout
    private lateinit var btnBack:          Button
    private lateinit var tvResultTitle:    TextView
    private lateinit var progressBar:      ProgressBar
    private lateinit var recyclerView:     RecyclerView
    private lateinit var btnShareResult:   Button
    private lateinit var btnEditTextResult:Button

    // ── 필터 탭 ───────────────────────────────────────────────────
    private lateinit var tabAll:   TextView
    private lateinit var tabBudan: TextView
    private lateinit var tabJuui:  TextView
    private lateinit var tabYuhyo: TextView

    // ── 온보딩 ───────────────────────────────────────────────────
    private lateinit var layoutOnboarding:   LinearLayout
    private lateinit var vpOnboarding:       ViewPager2
    private lateinit var layoutDots:         LinearLayout
    private lateinit var btnSkipOnboarding:  Button
    private lateinit var btnNextOnboarding:  Button

    // ── 인프라 ───────────────────────────────────────────────────
    private lateinit var cameraExecutor:  ExecutorService
    private var imageCapture: ImageCapture? = null
    private lateinit var llamaWrapper:    LlamaWrapper
    private lateinit var knowledgeBase:   LegalKnowledgeBase
    private lateinit var clauseAdapter:   ClausePagerAdapter
    private lateinit var textRecognizer:  TextRecognizer
    private var isAiReady = false
    private var dotViews: List<View> = emptyList()

    private val statePrefs by lazy { getSharedPreferences("session_state", Context.MODE_PRIVATE) }

    // ── 다중 페이지 상태 ──────────────────────────────────────────
    private val pages = mutableListOf<PageData>()
    private var articleBoundsList: List<List<RectF>> = emptyList()
    private var capturedBitmap: Bitmap? = null   // 이미지 오버레이에 표시되는 최종 비트맵

    // ── 갤러리 런처 ───────────────────────────────────────────────
    private val galleryLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let { processGalleryUri(it) }
    }

    // ══════════════════════════════════════════════════════════════
    // 생명주기
    // ══════════════════════════════════════════════════════════════

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        bindViews()
        setupRecyclerView()
        setupClickListeners()
        setupBackHandler()
        setupFilterTabs()
        applyNavigationBarInsets()

        cameraExecutor = Executors.newSingleThreadExecutor()
        llamaWrapper   = LlamaWrapper()
        knowledgeBase  = LegalKnowledgeBase(this)
        textRecognizer = TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())

        checkCameraPermission()
        loadModel()
        checkOnboarding()
    }

    override fun onPause() {
        super.onPause()
        saveSessionState()
    }

    // ══════════════════════════════════════════════════════════════
    // 뷰 바인딩
    // ══════════════════════════════════════════════════════════════

    private fun bindViews() {
        layoutCamera     = findViewById(R.id.layoutCamera)
        previewView      = findViewById(R.id.previewView)
        cameraGuideView  = findViewById(R.id.cameraGuideView)
        btnCapture       = findViewById(R.id.btnCapture)
        btnGallery       = findViewById(R.id.btnGallery)
        btnAnalyzeText   = findViewById(R.id.btnAnalyzeText)
        tvStatus         = findViewById(R.id.tvStatus)
        etManualInput    = findViewById(R.id.etManualInput)
        tvToggleManual   = findViewById(R.id.tvToggleManual)
        scrollThumbnails = findViewById(R.id.scrollThumbnails)
        layoutThumbnails = findViewById(R.id.layoutThumbnails)
        scrollCameraPanel = findViewById(R.id.scrollCameraPanel)

        layoutImageOverlay = findViewById(R.id.layoutImageOverlay)
        contractImageView  = findViewById(R.id.contractImageView)
        tvImageStatus      = findViewById(R.id.tvImageStatus)
        btnBackFromImage   = findViewById(R.id.btnBackFromImage)
        btnEditText        = findViewById(R.id.btnEditText)
        btnShareImage      = findViewById(R.id.btnShareImage)
        btnViewList        = findViewById(R.id.btnViewList)
        progressBarImage   = findViewById(R.id.progressBarImage)

        layoutReview      = findViewById(R.id.layoutReview)
        tvReviewTitle     = findViewById(R.id.tvReviewTitle)
        btnBackFromReview = findViewById(R.id.btnBackFromReview)
        btnStartAnalysis  = findViewById(R.id.btnStartAnalysis)
        btnAddArticle     = findViewById(R.id.btnAddArticle)
        recyclerReview    = findViewById(R.id.recyclerReview)

        articleEditAdapter = ArticleEditAdapter()
        recyclerReview.layoutManager = LinearLayoutManager(this)
        recyclerReview.adapter = articleEditAdapter

        layoutResult      = findViewById(R.id.layoutResult)
        btnBack           = findViewById(R.id.btnBack)
        tvResultTitle     = findViewById(R.id.tvResultTitle)
        progressBar       = findViewById(R.id.progressBar)
        recyclerView      = findViewById(R.id.recyclerView)
        btnShareResult    = findViewById(R.id.btnShareResult)
        btnEditTextResult = findViewById(R.id.btnEditTextResult)

        tabAll   = findViewById(R.id.tabAll)
        tabBudan = findViewById(R.id.tabBudan)
        tabJuui  = findViewById(R.id.tabJuui)
        tabYuhyo = findViewById(R.id.tabYuhyo)

        layoutOnboarding  = findViewById(R.id.layoutOnboarding)
        vpOnboarding      = findViewById(R.id.vpOnboarding)
        layoutDots        = findViewById(R.id.layoutDots)
        btnSkipOnboarding = findViewById(R.id.btnSkipOnboarding)
        btnNextOnboarding = findViewById(R.id.btnNextOnboarding)
    }

    private fun setupRecyclerView() {
        clauseAdapter = ClausePagerAdapter()
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = clauseAdapter
    }

    // ══════════════════════════════════════════════════════════════
    // 클릭 리스너
    // ══════════════════════════════════════════════════════════════

    private fun setupClickListeners() {
        // 카메라 화면
        btnCapture.setOnClickListener {
            if (isAiReady) takePhotoAndOCR() else toast("AI 모델 준비 중입니다.")
        }
        btnGallery.setOnClickListener {
            if (isAiReady) galleryLauncher.launch("image/*") else toast("AI 모델 준비 중입니다.")
        }
        btnAnalyzeText.setOnClickListener { onAnalyzeClicked() }
        tvToggleManual.setOnClickListener { toggleManualInput() }
        etManualInput.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) scrollCameraPanel.postDelayed({
                scrollCameraPanel.fullScroll(View.FOCUS_DOWN)
            }, 300)
        }

        // 조항 검토 화면
        btnBackFromReview.setOnClickListener  { showCameraScreen() }
        btnStartAnalysis.setOnClickListener   { onStartAnalysisFromReview() }
        btnAddArticle.setOnClickListener      { articleEditAdapter.addArticle(""); scrollToLastArticle() }

        // 이미지 오버레이 화면
        btnBackFromImage.setOnClickListener   { showCameraScreen() }
        btnViewList.setOnClickListener        { showResultFromImage() }
        btnEditText.setOnClickListener        { showTextEditDialog() }
        btnShareImage.setOnClickListener      { shareResult(fromImage = true) }
        contractImageView.onOverlayTapped     = { idx -> showClauseQuickDialog(idx) }

        // 결과 목록 화면
        btnBack.setOnClickListener            { navigateBack() }
        btnShareResult.setOnClickListener     { shareResult(fromImage = false) }
        btnEditTextResult.setOnClickListener  { showTextEditDialog() }

        // 온보딩
        btnSkipOnboarding.setOnClickListener  { dismissOnboarding() }
        btnNextOnboarding.setOnClickListener  { onNextOnboarding() }
    }

    // ══════════════════════════════════════════════════════════════
    // 뒤로가기
    // ══════════════════════════════════════════════════════════════

    private fun setupBackHandler() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    layoutOnboarding.visibility  == View.VISIBLE -> dismissOnboarding()
                    layoutResult.visibility      == View.VISIBLE -> navigateBack()
                    layoutImageOverlay.visibility == View.VISIBLE -> showCameraScreen()
                    layoutReview.visibility      == View.VISIBLE -> showCameraScreen()
                    else -> { isEnabled = false; onBackPressedDispatcher.onBackPressed() }
                }
            }
        })
    }

    private fun navigateBack() {
        if (capturedBitmap != null) {
            layoutResult.visibility       = View.GONE
            layoutImageOverlay.visibility = View.VISIBLE
        } else {
            showCameraScreen()
        }
    }

    // ══════════════════════════════════════════════════════════════
    // 필터 탭
    // ══════════════════════════════════════════════════════════════

    private fun setupFilterTabs() {
        val tabs = listOf(tabAll to "", tabBudan to "부당", tabJuui to "주의", tabYuhyo to "유효")
        tabs.forEach { (tab, verdict) ->
            tab.setOnClickListener {
                clauseAdapter.filterByVerdict(verdict)
                tabs.forEach { (t, _) -> setTabSelected(t, false) }
                setTabSelected(tab, true)
            }
        }
    }

    private fun applyNavigationBarInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(window.decorView) { _, insets ->
            val imeBottom = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            val navBottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            val bottomPad = maxOf(imeBottom, navBottom)
            listOf(layoutCamera, layoutReview, layoutImageOverlay, layoutResult, layoutOnboarding)
                .forEach { it.setPadding(0, 0, 0, bottomPad) }
            if (imeBottom > 0 && etManualInput.visibility == View.VISIBLE) {
                scrollCameraPanel.post { scrollCameraPanel.fullScroll(View.FOCUS_DOWN) }
            }
            insets
        }
    }

    private fun setTabSelected(tab: TextView, selected: Boolean) {
        tab.setTextColor(if (selected) 0xFF1976D2.toInt() else 0xFF8B949E.toInt())
        tab.setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
        tab.background = if (selected) getDrawable(R.drawable.tab_underline) else null
    }

    private fun updateTabCounts() {
        val b = clauseAdapter.getVerdictCount("부당")
        val j = clauseAdapter.getVerdictCount("주의")
        val y = clauseAdapter.getVerdictCount("유효")
        tabBudan.text = if (b > 0) "부당 ($b)" else "부당"
        tabJuui.text  = if (j > 0) "주의 ($j)" else "주의"
        tabYuhyo.text = if (y > 0) "유효 ($y)" else "유효"
    }

    // ══════════════════════════════════════════════════════════════
    // 화면 전환
    // ══════════════════════════════════════════════════════════════

    private fun showCameraScreen() {
        capturedBitmap    = null
        articleBoundsList = emptyList()
        layoutCamera.visibility       = View.VISIBLE
        layoutReview.visibility       = View.GONE
        layoutResult.visibility       = View.GONE
        layoutImageOverlay.visibility = View.GONE
        btnBack.text = "← 촬영"
        tabBudan.text = "부당"; tabJuui.text = "주의"; tabYuhyo.text = "유효"
    }

    /** OCR 완료 후 조항 검토 화면 표시 */
    private fun showReviewScreen(articles: List<String>) {
        tvReviewTitle.text = "조항 검토  (${articles.size}개)"
        articleEditAdapter.setArticles(articles)
        layoutCamera.visibility       = View.GONE
        layoutReview.visibility       = View.VISIBLE
        layoutResult.visibility       = View.GONE
        layoutImageOverlay.visibility = View.GONE
    }

    /** 검토 화면 → 분석 시작 */
    private fun onStartAnalysisFromReview() {
        val edited = articleEditAdapter.getArticles()
        if (edited.isEmpty()) { toast("조항이 없습니다. 추가하거나 다시 촬영해주세요."); return }
        if (!isAiReady)       { toast("AI 모델 준비 중입니다."); return }

        if (pages.isNotEmpty()) {
            // 이미지 오버레이 경로
            val stitched = stitchPages()
            capturedBitmap    = stitched
            articleBoundsList = buildCombinedBoundsForEdited(edited)
            clauseAdapter.setItems(edited.mapIndexed { i, t -> ClauseResult(index = i, clauseText = t) })
            contractImageView.setBitmap(stitched)
            showImageOverlayScreen(edited)
            analyzeWithAI(edited)
        } else {
            // 수기 텍스트 전용 경로
            capturedBitmap    = null
            articleBoundsList = emptyList()
            runAnalysis(edited)
        }
    }

    private fun scrollToLastArticle() {
        recyclerReview.post {
            recyclerReview.smoothScrollToPosition(articleEditAdapter.itemCount - 1)
        }
    }

    private fun showResultScreen(articles: List<String>) {
        tvResultTitle.text = "분석 결과 — ${articles.size}개 조항"
        resetToAllTab()
        layoutCamera.visibility       = View.GONE
        layoutResult.visibility       = View.VISIBLE
        layoutImageOverlay.visibility = View.GONE
        progressBar.visibility        = View.VISIBLE
        btnBack.text = "← 촬영"
    }

    private fun showImageOverlayScreen(articles: List<String>) {
        tvResultTitle.text = "분석 결과 — ${articles.size}개 조항"
        resetToAllTab()
        layoutCamera.visibility       = View.GONE
        layoutResult.visibility       = View.GONE
        layoutImageOverlay.visibility = View.VISIBLE
        progressBarImage.visibility   = View.VISIBLE
        tvImageStatus.text = "${articles.size}개 조항 분석 중..."
        toast("핀치하여 확대  ·  조항 영역을 탭하면 분석 결과가 표시됩니다", long = true)
    }

    private fun showResultFromImage(scrollToArticleIndex: Int = -1) {
        layoutImageOverlay.visibility = View.GONE
        layoutResult.visibility       = View.VISIBLE
        btnBack.text = "← 이미지"
        resetToAllTab()
        if (scrollToArticleIndex >= 0) {
            recyclerView.post {
                val pos = clauseAdapter.positionOf(scrollToArticleIndex)
                if (pos >= 0) (recyclerView.layoutManager as? LinearLayoutManager)
                    ?.scrollToPositionWithOffset(pos, 0)
            }
        }
    }

    private fun resetToAllTab() {
        listOf(tabAll, tabBudan, tabJuui, tabYuhyo).forEach { setTabSelected(it, false) }
        setTabSelected(tabAll, true)
        clauseAdapter.filterByVerdict("")
    }

    // ══════════════════════════════════════════════════════════════
    // 수기 입력 토글
    // ══════════════════════════════════════════════════════════════

    private fun toggleManualInput() {
        val visible = etManualInput.visibility == View.VISIBLE
        etManualInput.visibility = if (visible) View.GONE else View.VISIBLE
        tvToggleManual.text = if (visible) "✏️  수기 입력 추가  ▼" else "✏️  수기 입력 숨기기  ▲"
        if (!visible) {
            etManualInput.requestFocus()
            scrollCameraPanel.postDelayed({
                scrollCameraPanel.fullScroll(View.FOCUS_DOWN)
            }, 300)
        }
    }

    // ══════════════════════════════════════════════════════════════
    // 텍스트 편집 다이얼로그 (OCR 수정 + 수기 추가)
    // ══════════════════════════════════════════════════════════════

    private fun showTextEditDialog() {
        val combined = pages.joinToString("\n\n") { it.ocrText }
            .let { if (etManualInput.text.isNotBlank()) "$it\n\n${etManualInput.text}" else it }
            .trim()

        val et = EditText(this).apply {
            setText(combined)
            setTextColor(0xFF212121.toInt())
            setHintTextColor(0xFF999999.toInt())
            hint = "OCR 결과를 수정하거나 내용을 추가하세요"
            textSize = 13f
            gravity = android.view.Gravity.TOP
            setPadding(48, 32, 48, 16)
            minLines = 8
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                        android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }

        AlertDialog.Builder(this)
            .setTitle("📝 텍스트 편집")
            .setView(et)
            .setPositiveButton("재분석") { _, _ ->
                val newText = et.text.toString().trim()
                if (newText.isEmpty()) { toast("내용이 없습니다."); return@setPositiveButton }
                if (!isAiReady) { toast("AI 모델 준비 중입니다."); return@setPositiveButton }
                etManualInput.setText(newText)
                articleBoundsList = emptyList()   // 이미지 오버레이 매핑 해제
                capturedBitmap = null
                runAnalysis(splitIntoArticles(newText))
            }
            .setNeutralButton("수기 추가만") { _, _ ->
                etManualInput.setText(et.text)
                etManualInput.visibility = View.VISIBLE
                tvToggleManual.text = "✏️  수기 입력 숨기기  ▲"
                if (layoutCamera.visibility != View.VISIBLE) showCameraScreen()
                toast("수정된 내용이 입력란에 반영됐습니다. '분석 시작'을 눌러주세요.")
            }
            .setNegativeButton("취소", null)
            .show()
    }

    // ══════════════════════════════════════════════════════════════
    // 조항 팝업 (이미지 오버레이 탭)
    // ══════════════════════════════════════════════════════════════

    private fun showClauseQuickDialog(articleIndex: Int) {
        val result = clauseAdapter.getItem(articleIndex)
        if (result == null || result.isLoading) {
            toast("아직 분석 중입니다. 잠시 후 다시 탭하세요.")
            return
        }
        val verdictLabel = when (result.verdict) {
            "부당" -> "⛔ 부당"
            "주의" -> "⚠️ 주의"
            "유효" -> "✅ 유효"
            else   -> result.verdict
        }
        val body = buildString {
            append("【 $verdictLabel 】\n\n")
            if (result.analysis.isNotEmpty())  append("[분석] ${result.analysis}\n\n")
            if (result.basis.isNotEmpty())     append("[근거] ${result.basis}\n\n")
            if (result.suggestion.isNotEmpty()) append("[수정 제안] ${result.suggestion}")
        }.trimEnd()

        val tv = TextView(this).apply {
            text = body; textSize = 14f
            setPadding(48, 32, 48, 16)
            setTextColor(0xFF212121.toInt())
            movementMethod = ScrollingMovementMethod()
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("조항 ${articleIndex + 1}")
            .setView(tv)
            .setPositiveButton("닫기", null)
            .setNeutralButton("전체 목록") { _, _ -> showResultFromImage(articleIndex) }

        // 수정 제안 복사 버튼
        if (result.suggestion.isNotEmpty()) {
            dialog.setNegativeButton("📋 제안 복사") { _, _ ->
                val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("수정 제안", result.suggestion))
                toast("수정 제안이 클립보드에 복사됐습니다")
            }
        }
        dialog.show()
    }

    // ══════════════════════════════════════════════════════════════
    // 공유
    // ══════════════════════════════════════════════════════════════

    private fun shareResult(fromImage: Boolean) {
        AlertDialog.Builder(this)
            .setTitle("공유 방법 선택")
            .setItems(arrayOf("📸  이미지로 공유 (오버레이 포함)", "📄  텍스트 요약 공유")) { _, which ->
                when (which) {
                    0 -> shareAsImage()
                    1 -> shareAsText()
                }
            }
            .show()
    }

    private fun shareAsImage() {
        val bmp = contractImageView.renderFull()
        if (bmp == null) { toast("공유할 이미지가 없습니다."); return }
        thread {
            val file = File(cacheDir, "analysis_result.jpg")
            FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            val uri = FileProvider.getUriForFile(this, "$packageName.provider", file)
            runOnUiThread {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "image/jpeg"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(intent, "계약서 분석 이미지 공유"))
            }
        }
    }

    private fun shareAsText() {
        val items = clauseAdapter.getAllItems().filter { !it.isLoading }
        if (items.isEmpty()) { toast("아직 분석 결과가 없습니다."); return }
        val b = items.count { it.verdict == "부당" }
        val j = items.count { it.verdict == "주의" }
        val y = items.count { it.verdict == "유효" }
        val text = buildString {
            append("📋 계약서 분석 결과\n")
            append("⛔ 부당 ${b}건  ⚠️ 주의 ${j}건  ✅ 유효 ${y}건\n\n")
            items.forEach { item ->
                val badge = when (item.verdict) { "부당" -> "⛔"; "주의" -> "⚠️"; "유효" -> "✅"; else -> "•" }
                append("$badge ${item.clauseText.lines().firstOrNull()?.take(40) ?: ""}\n")
                if (item.analysis.isNotEmpty()) append("   → ${item.analysis.take(60)}\n")
                if (item.suggestion.isNotEmpty()) append("   💡 ${item.suggestion.take(60)}\n")
                append("\n")
            }
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(intent, "분석 결과 공유"))
    }

    // ══════════════════════════════════════════════════════════════
    // 온보딩
    // ══════════════════════════════════════════════════════════════

    private fun checkOnboarding() {
        val prefs = getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("onboarding_done", false)) {
            showOnboarding()
        }
    }

    private fun showOnboarding() {
        layoutOnboarding.visibility = View.VISIBLE

        val pages = listOf(
            Triple("📷", "계약서를 찍어보세요",
                "카메라로 직접 촬영하거나\n갤러리에서 사진을 불러오세요\n여러 페이지도 한 번에 분석 가능"),
            Triple("🤖", "AI가 조항을 분석합니다",
                "온디바이스 AI가 계약서의\n모든 특약 조항을 분석해드립니다\n인터넷 연결 없이 동작합니다"),
            Triple("🔍", "결과를 확인하세요",
                "⛔  빨강: 부당 조항 (법적 문제 가능)\n⚠️  주황: 주의 조항 (불리한 내용)\n✅  초록: 유효 조항 (문제 없음)")
        )

        vpOnboarding.adapter = object : androidx.recyclerview.widget.RecyclerView.Adapter<
                androidx.recyclerview.widget.RecyclerView.ViewHolder>() {
            override fun getItemCount() = pages.size
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
                object : androidx.recyclerview.widget.RecyclerView.ViewHolder(
                    LayoutInflater.from(parent.context).inflate(R.layout.item_onboarding, parent, false)
                ) {}
            override fun onBindViewHolder(holder: androidx.recyclerview.widget.RecyclerView.ViewHolder, position: Int) {
                val (emoji, title, desc) = pages[position]
                holder.itemView.findViewById<TextView>(R.id.tvOnboardingEmoji).text  = emoji
                holder.itemView.findViewById<TextView>(R.id.tvOnboardingTitle).text  = title
                holder.itemView.findViewById<TextView>(R.id.tvOnboardingDesc).text   = desc
            }
        }

        // 점 인디케이터 초기화 (뷰 한 번만 생성)
        dotViews = (0 until pages.size).map {
            View(this).apply {
                layoutParams = LinearLayout.LayoutParams(8.dp, 8.dp).apply { marginEnd = 8.dp }
                background = getDrawable(android.R.drawable.presence_invisible)
                alpha = 0.4f
            }.also { layoutDots.addView(it) }
        }
        updateDots(0)
        vpOnboarding.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                updateDots(position)
                btnNextOnboarding.text = if (position == pages.size - 1) "시작하기" else "다음 →"
            }
        })
    }

    private fun updateDots(current: Int) {
        dotViews.forEachIndexed { i, dot ->
            val selected = i == current
            val size = if (selected) 12.dp else 8.dp
            val lp = dot.layoutParams as LinearLayout.LayoutParams
            lp.width = size; lp.height = size
            dot.layoutParams = lp
            dot.background = getDrawable(
                if (selected) android.R.drawable.presence_online
                else android.R.drawable.presence_invisible
            )
            dot.alpha = if (selected) 1f else 0.4f
        }
    }

    private fun onNextOnboarding() {
        val last = (vpOnboarding.adapter?.itemCount ?: 1) - 1
        if (vpOnboarding.currentItem < last) {
            vpOnboarding.currentItem = vpOnboarding.currentItem + 1
        } else {
            dismissOnboarding()
        }
    }

    private fun dismissOnboarding() {
        layoutOnboarding.visibility = View.GONE
        getSharedPreferences("app_prefs", Context.MODE_PRIVATE).edit()
            .putBoolean("onboarding_done", true).apply()
    }

    // ══════════════════════════════════════════════════════════════
    // 모델 로딩
    // ══════════════════════════════════════════════════════════════

    private fun loadModel() {
        val modelFile = File(filesDir, "model_q4.gguf")
        tvStatus.text = "AI 모델 로딩 중..."
        btnCapture.isEnabled = false; btnGallery.isEnabled = false

        thread {
            try {
                if (!modelFile.exists() || modelFile.length() == 0L) {
                    runOnUiThread { tvStatus.text = "모델 복사 중... (최초 1회)" }
                    assets.open("model_q4.gguf").use { i ->
                        FileOutputStream(modelFile).use { o -> i.copyTo(o) }
                    }
                    val assetSize = assets.openFd("model_q4.gguf").use { it.length }
                    if (modelFile.length() != assetSize) throw IOException("모델 파일 크기 불일치")
                }
                if (!modelFile.exists())  throw FileNotFoundException("모델 파일이 없습니다.")
                if (!modelFile.canRead()) throw SecurityException("모델 파일 읽기 권한 없음")

                runOnUiThread { tvStatus.text = "모델 RAM 적재 중..." }
                val result = llamaWrapper.loadModel(modelFile.absolutePath)
                runOnUiThread {
                    if (result == "SUCCESS") {
                        tvStatus.text = "✅ AI 준비 완료  ·  계약서를 촬영하세요"
                        isAiReady = true
                        btnCapture.isEnabled = true; btnGallery.isEnabled = true
                        updateAnalyzeButton()
                        restoreSessionState()
                    } else {
                        tvStatus.text = "❌ $result"
                        btnCapture.isEnabled = true; btnGallery.isEnabled = true
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    tvStatus.text = "오류: ${e.javaClass.simpleName} — ${e.message}"
                    btnCapture.isEnabled = true; btnGallery.isEnabled = true
                }
            }
        }
    }

    // ══════════════════════════════════════════════════════════════
    // 세션 상태 저장 / 복원 (홈→복귀 시 상태 유지)
    // ══════════════════════════════════════════════════════════════

    private fun saveSessionState() {
        val screen = when {
            layoutResult.visibility       == View.VISIBLE -> "result"
            layoutImageOverlay.visibility == View.VISIBLE -> "image"
            layoutReview.visibility       == View.VISIBLE -> "review"
            else                                          -> "camera"
        }
        val completedItems = clauseAdapter.getAllItems().filter { !it.isLoading }

        if (screen == "camera" && pages.isEmpty() && completedItems.isEmpty()) {
            statePrefs.edit().remove("has_session").commit()
            return
        }

        statePrefs.edit().apply {
            putBoolean("has_session",  true)
            putString("screen",        screen)
            putString("manual_text",   etManualInput.text.toString())
            putBoolean("has_captured", capturedBitmap != null)

            putInt("page_count", pages.size)
            pages.forEachIndexed { i, page ->
                val camFile = File(cacheDir, "page_$i.jpg")
                val galFile = File(cacheDir, "gallery_page_$i.jpg")
                val path = when {
                    camFile.exists() -> camFile.absolutePath
                    galFile.exists() -> galFile.absolutePath
                    else             -> ""
                }
                putString("page_file_$i", path)
                putString("page_ocr_$i",  page.ocrText.take(8000))
            }

            putInt("result_count", completedItems.size)
            completedItems.forEachIndexed { i, item ->
                putInt   ("clause_idx_$i",     item.index)
                putString("clause_text_$i",    item.clauseText.take(2000))
                putString("clause_verdict_$i", item.verdict)
                putString("clause_analy_$i",   item.analysis.take(1000))
                putString("clause_basis_$i",   item.basis.take(500))
                putString("clause_sug_$i",     item.suggestion.take(500))
            }

            val joined = articleEditAdapter.getArticles()
                .joinToString("") { it.take(2000) }
            putString("review_arts", joined)
        }.commit()
    }

    private fun restoreSessionState() {
        if (!statePrefs.getBoolean("has_session", false)) return
        if (layoutOnboarding.visibility == View.VISIBLE) return

        val screen      = statePrefs.getString("screen",       "camera") ?: "camera"
        val hasCaptured = statePrefs.getBoolean("has_captured", false)
        val manualText  = statePrefs.getString("manual_text",  "") ?: ""
        val pageCount   = statePrefs.getInt("page_count", 0)
        val resultCount = statePrefs.getInt("result_count", 0)

        thread {
            val loadedPages = mutableListOf<PageData>()
            repeat(pageCount) { i ->
                val path = statePrefs.getString("page_file_$i", "") ?: ""
                val ocr  = statePrefs.getString("page_ocr_$i",  "") ?: ""
                if (path.isNotEmpty() && File(path).exists()) {
                    BitmapFactory.decodeFile(path)?.let { bmp ->
                        loadedPages.add(PageData(bmp, ocr, emptyList()))
                    }
                }
            }

            runOnUiThread {
                pages.addAll(loadedPages)
                if (pages.isNotEmpty()) {
                    rebuildThumbnails()
                    updateAnalyzeButton()
                    tvStatus.text = "✅ ${pages.size}페이지 복원됨  ·  촬영 계속하거나 분석 시작"
                }

                if (manualText.isNotEmpty()) etManualInput.setText(manualText)

                if (resultCount > 0) {
                    val items = (0 until resultCount).map { i ->
                        ClauseResult(
                            index      = statePrefs.getInt("clause_idx_$i", i),
                            clauseText = statePrefs.getString("clause_text_$i",    "") ?: "",
                            verdict    = statePrefs.getString("clause_verdict_$i", "") ?: "",
                            analysis   = statePrefs.getString("clause_analy_$i",   "") ?: "",
                            basis      = statePrefs.getString("clause_basis_$i",   "") ?: "",
                            suggestion = statePrefs.getString("clause_sug_$i",     "") ?: "",
                            isLoading  = false
                        )
                    }
                    clauseAdapter.setItems(items)
                    updateTabCounts()
                }

                if (hasCaptured && pages.isNotEmpty()) {
                    capturedBitmap = stitchPages()
                    contractImageView.setBitmap(capturedBitmap!!)
                }

                val joinedArts = statePrefs.getString("review_arts", "") ?: ""
                val reviewArts = if (joinedArts.isNotEmpty())
                    joinedArts.split("").filter { it.isNotBlank() }
                else emptyList()
                if (reviewArts.isNotEmpty()) articleEditAdapter.setArticles(reviewArts)

                when (screen) {
                    "result" -> if (resultCount > 0) {
                        tvResultTitle.text = "분석 결과 — ${resultCount}개 조항"
                        resetToAllTab()
                        layoutCamera.visibility       = View.GONE
                        layoutResult.visibility       = View.VISIBLE
                        layoutImageOverlay.visibility = View.GONE
                        layoutReview.visibility       = View.GONE
                        progressBar.visibility        = View.GONE
                        btnBack.text = if (hasCaptured) "← 이미지" else "← 촬영"
                    }
                    "image"  -> if (capturedBitmap != null && resultCount > 0) {
                        val cnt = clauseAdapter.getAllItems().size
                        tvResultTitle.text = "분석 결과 — ${cnt}개 조항"
                        resetToAllTab()
                        layoutCamera.visibility       = View.GONE
                        layoutResult.visibility       = View.GONE
                        layoutImageOverlay.visibility = View.VISIBLE
                        layoutReview.visibility       = View.GONE
                        progressBarImage.visibility   = View.GONE
                        tvImageStatus.text = buildString {
                            val b = clauseAdapter.getVerdictCount("부당")
                            val j = clauseAdapter.getVerdictCount("주의")
                            val y = clauseAdapter.getVerdictCount("유효")
                            if (b > 0) append("⛔ 부당 ${b}건  ")
                            if (j > 0) append("⚠️ 주의 ${j}건  ")
                            if (y > 0) append("✅ 유효 ${y}건")
                        }.trim().ifEmpty { "분석 완료 — 조항을 탭하세요" }
                    } else if (resultCount > 0) {
                        tvResultTitle.text = "분석 결과 — ${resultCount}개 조항"
                        resetToAllTab()
                        layoutCamera.visibility       = View.GONE
                        layoutResult.visibility       = View.VISIBLE
                        layoutImageOverlay.visibility = View.GONE
                        layoutReview.visibility       = View.GONE
                        progressBar.visibility        = View.GONE
                        btnBack.text = "← 촬영"
                    }
                    "review" -> if (reviewArts.isNotEmpty()) showReviewScreen(reviewArts)
                }
            }
        }
    }

    // ══════════════════════════════════════════════════════════════
    // 카메라
    // ══════════════════════════════════════════════════════════════

    private fun checkCameraPermission() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED) startCamera()
        else ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.CAMERA), 100)
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider = future.get()
            val preview  = Preview.Builder().build().also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }
            imageCapture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                .build()
            try {
                provider.unbindAll()
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture)
            } catch (e: Exception) {
                Log.e("CAM", "카메라 시작 실패: ${e.message}")
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun takePhotoAndOCR() {
        val ic = imageCapture ?: return
        btnCapture.isEnabled = false; btnGallery.isEnabled = false
        tvStatus.text = "촬영 중..."

        val photoFile = File(cacheDir, "page_${pages.size}.jpg")
        val outputOptions = ImageCapture.OutputFileOptions.Builder(photoFile).build()

        ic.takePicture(outputOptions, cameraExecutor,
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    processPhotoFile(photoFile)
                }
                override fun onError(exc: ImageCaptureException) {
                    runOnUiThread {
                        tvStatus.text = "촬영 실패: ${exc.message}"
                        btnCapture.isEnabled = true; btnGallery.isEnabled = true
                    }
                }
            })
    }

    // ══════════════════════════════════════════════════════════════
    // 갤러리
    // ══════════════════════════════════════════════════════════════

    private fun processGalleryUri(uri: Uri) {
        btnCapture.isEnabled = false; btnGallery.isEnabled = false
        tvStatus.text = "이미지 불러오는 중..."
        thread {
            try {
                // URI → 캐시 파일로 복사
                val file = File(cacheDir, "gallery_page_${pages.size}.jpg")
                contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(file).use { output -> input.copyTo(output) }
                }
                processPhotoFile(file)
            } catch (e: Exception) {
                runOnUiThread {
                    tvStatus.text = "갤러리 이미지 불러오기 실패: ${e.message}"
                    btnCapture.isEnabled = true; btnGallery.isEnabled = true
                }
            }
        }
    }

    // ══════════════════════════════════════════════════════════════
    // 사진 처리 (파일 → Bitmap + OCR → 페이지 추가)
    // ══════════════════════════════════════════════════════════════

    private fun processPhotoFile(file: File) {
        val sizeOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, sizeOpts)
        val exif = ExifInterface(file.absolutePath)
        val orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)

        val (rawW, rawH) = sizeOpts.outWidth to sizeOpts.outHeight
        val (fullW, fullH) = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_ROTATE_270,
            ExifInterface.ORIENTATION_TRANSVERSE, ExifInterface.ORIENTATION_TRANSPOSE -> rawH to rawW
            else -> rawW to rawH
        }
        val sampleSize = calcSampleSize(fullW, fullH, 1280, 1920)
        val loadOpts   = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        var bmp        = BitmapFactory.decodeFile(file.absolutePath, loadOpts)
        bmp = applyExifRotation(bmp, orientation)

        // OCR 좌표 → 다운샘플 비트맵 좌표 변환 비율 (크롭 전에 계산)
        val bitmapScaleX = bmp.width.toFloat()  / fullW
        val bitmapScaleY = bmp.height.toFloat() / fullH

        // 가이드 영역으로 비트맵 크롭 (표시용 + OCR 노이즈 감소)
        val (croppedBmp, cropOffX, cropOffY) = cropBitmapToGuide(bmp)
        bmp = croppedBmp

        runOnUiThread { tvStatus.text = "OCR 인식 중 (페이지 ${pages.size + 1})..." }

        // OCR은 원본 파일 기준 (최대 화질), 좌표는 bitmapScale + cropOffset 으로 보정
        val image = InputImage.fromFilePath(this, Uri.fromFile(file))
        textRecognizer.process(image)
            .addOnSuccessListener { visionText ->
                val rawBlocks = visionText.textBlocks.filter { isContractContent(it.text) }
                val sortedBlocks = detectColumnsAndSort(rawBlocks)

                val sb = StringBuilder()
                val blockRanges = mutableListOf<Triple<Int, Int, RectF>>()
                for (block in sortedBlocks) {
                    val start = sb.length
                    sb.append(block.text).append("\n")
                    val r = block.boundingBox
                    blockRanges.add(Triple(start, sb.length,
                        if (r != null) RectF(
                            r.left   * bitmapScaleX - cropOffX,
                            r.top    * bitmapScaleY - cropOffY,
                            r.right  * bitmapScaleX - cropOffX,
                            r.bottom * bitmapScaleY - cropOffY
                        )
                        else RectF()))
                }

                val pageData = PageData(bmp, sb.toString(), blockRanges)
                runOnUiThread { addPage(pageData) }
            }
            .addOnFailureListener { e ->
                runOnUiThread {
                    tvStatus.text = "OCR 실패: ${e.message}"
                    btnCapture.isEnabled = true; btnGallery.isEnabled = true
                }
            }
    }

    /** 가이드 뷰 영역에 맞게 비트맵을 크롭. Triple(크롭된비트맵, offsetX, offsetY) 반환 */
    private fun cropBitmapToGuide(bmp: Bitmap): Triple<Bitmap, Float, Float> {
        val guideRect = cameraGuideView.getGuideRectF()
        val prevW = previewView.width.toFloat()
        val prevH = previewView.height.toFloat()
        if (guideRect == null || prevW <= 0 || prevH <= 0) return Triple(bmp, 0f, 0f)

        val bmpW = bmp.width.toFloat()
        val bmpH = bmp.height.toFloat()

        // PreviewView는 FILL_CENTER: 비율 유지하며 뷰를 채움 (긴 쪽 기준 스케일)
        val scale = maxOf(prevW / bmpW, prevH / bmpH)
        val displayOffsetX = (prevW - bmpW * scale) / 2f
        val displayOffsetY = (prevH - bmpH * scale) / 2f

        // 가이드 좌표(뷰 기준) → 비트맵 좌표
        val cropLeft   = ((guideRect.left   - displayOffsetX) / scale).coerceIn(0f, bmpW - 1f).toInt()
        val cropTop    = ((guideRect.top    - displayOffsetY) / scale).coerceIn(0f, bmpH - 1f).toInt()
        val cropRight  = ((guideRect.right  - displayOffsetX) / scale).coerceIn(0f, bmpW).toInt()
        val cropBottom = ((guideRect.bottom - displayOffsetY) / scale).coerceIn(0f, bmpH).toInt()

        val cropW = (cropRight - cropLeft).coerceAtLeast(1)
        val cropH = (cropBottom - cropTop).coerceAtLeast(1)

        val cropped = Bitmap.createBitmap(bmp, cropLeft, cropTop, cropW, cropH)
        if (cropped !== bmp) bmp.recycle()
        return Triple(cropped, cropLeft.toFloat(), cropTop.toFloat())
    }

    /** 페이지 추가 후 UI 업데이트 (카메라 화면 유지) */
    private fun addPage(pageData: PageData) {
        pages.add(pageData)
        rebuildThumbnails()

        val ocrText = pages.joinToString("\n\n") { it.ocrText.trim() }
        etManualInput.setText(ocrText)
        etManualInput.setSelection(etManualInput.text.length)

        tvStatus.text = "✅ ${pages.size}페이지 추가됨  ·  촬영 계속하거나 분석 시작"
        btnCapture.isEnabled = true; btnGallery.isEnabled = true
        updateAnalyzeButton()
    }

    private fun rebuildThumbnails() {
        layoutThumbnails.removeAllViews()
        val sz = 64.dp
        pages.forEachIndexed { i, page ->
            val container = FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(sz, sz).apply { marginEnd = 6.dp }
            }
            val iv = ImageView(this).apply {
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageBitmap(page.bitmap)
                setOnClickListener { toast("페이지 ${i + 1}") }
            }
            val del = TextView(this).apply {
                val btnSz = 20.dp
                layoutParams = FrameLayout.LayoutParams(btnSz, btnSz, Gravity.TOP or Gravity.END)
                text = "✕"
                textSize = 9f
                gravity = Gravity.CENTER
                setTextColor(0xFFFFFFFF.toInt())
                setBackgroundColor(0xCC000000.toInt())
                setOnClickListener { deletePage(i) }
            }
            container.addView(iv)
            container.addView(del)
            layoutThumbnails.addView(container)
        }
        scrollThumbnails.visibility = if (pages.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun deletePage(index: Int) {
        pages[index].bitmap.recycle()
        pages.removeAt(index)
        rebuildThumbnails()

        val ocrText = pages.joinToString("\n\n") { it.ocrText.trim() }
        etManualInput.setText(ocrText)
        if (ocrText.isNotEmpty()) etManualInput.setSelection(ocrText.length)

        tvStatus.text = if (pages.isEmpty())
            "✅ AI 준비 완료  ·  계약서를 촬영하세요"
        else
            "✅ ${pages.size}페이지  ·  촬영 계속하거나 분석 시작"
        updateAnalyzeButton()
    }

    private fun updateAnalyzeButton() {
        val hasPages = pages.isNotEmpty()
        val hasText  = etManualInput.text.isNotBlank()
        btnAnalyzeText.isEnabled = isAiReady && (hasPages || hasText)
        btnAnalyzeText.text = when {
            hasPages -> "계약서 분석 시작  (${pages.size}페이지)"
            hasText  -> "텍스트 분석 시작"
            else     -> "분석 시작"
        }
    }

    // ══════════════════════════════════════════════════════════════
    // 분석 실행
    // ══════════════════════════════════════════════════════════════

    private fun onAnalyzeClicked() {
        if (!isAiReady) { toast("AI 모델 준비 중입니다."); return }

        // 먼저 조항 검토 화면 → 거기서 "분석 시작" 누르면 실제 분석
        val text = buildCombinedText().trim()
        if (text.isEmpty()) { toast("내용을 입력하거나 사진을 찍어주세요."); return }
        showReviewScreen(splitIntoArticles(text))
    }

    // ══════════════════════════════════════════════════════════════
    // 다중 페이지 이어붙이기
    // ══════════════════════════════════════════════════════════════

    private fun stitchPages(): Bitmap {
        if (pages.size == 1) return pages[0].bitmap
        val maxW    = pages.maxOf { it.bitmap.width }
        val totalH  = pages.sumOf { it.bitmap.height }
        val result  = Bitmap.createBitmap(maxW, totalH, Bitmap.Config.ARGB_8888)
        val canvas  = Canvas(result)
        var y = 0
        pages.forEach { canvas.drawBitmap(it.bitmap, 0f, y.toFloat(), null); y += it.bitmap.height }
        return result
    }

    private fun buildCombinedText(): String =
        pages.joinToString("\n\n") { it.ocrText }
            .let {
                val manual = etManualInput.text.toString().trim()
                if (manual.isNotEmpty()) "$it\n\n$manual" else it
            }

    /** 사용자가 편집한 조항 텍스트를 기준으로 bounding rect 재매핑 */
    private fun buildCombinedBoundsForEdited(editedArticles: List<String>): List<List<RectF>> {
        val combinedText = buildCombinedText()
        var textOffset = 0; var yOffset = 0
        val allRanges = mutableListOf<Triple<Int, Int, RectF>>()
        pages.forEach { page ->
            page.blockRanges.forEach { (bs, be, rect) ->
                allRanges.add(Triple(bs + textOffset, be + textOffset,
                    RectF(rect.left, rect.top + yOffset, rect.right, rect.bottom + yOffset)))
            }
            textOffset += page.ocrText.length + 2
            yOffset    += page.bitmap.height
        }
        var searchPos = 0
        return editedArticles.map { article ->
            val key      = article.take(20).trim()
            val artStart = combinedText.indexOf(key, searchPos).let { if (it >= 0) it else searchPos }
            searchPos    = artStart + 1
            allRanges.filter { (bs, be, _) -> bs < artStart + article.length && be > artStart }.map { it.third }
        }
    }

    // ══════════════════════════════════════════════════════════════
    // 분석 진입점
    // ══════════════════════════════════════════════════════════════

    private fun runAnalysis(articles: List<String>) {
        clauseAdapter.setItems(articles.mapIndexed { i, t -> ClauseResult(index = i, clauseText = t) })
        showResultScreen(articles)
        analyzeWithAI(articles)
    }

    // ══════════════════════════════════════════════════════════════
    // AI 분석
    // ══════════════════════════════════════════════════════════════

    private fun analyzeWithAI(articles: List<String>) {
        thread {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            var budanCnt = 0; var juuiCnt = 0; var yuhyoCnt = 0

            try {
                articles.forEachIndexed { i, article ->
                    val retrieved  = knowledgeBase.search(article)
                    val context    = if (!retrieved.isEmpty) retrieved.toPromptContext() else ""
                    val ragSection = if (context.isNotEmpty()) "\n참고: $context\n" else ""

                    val prompt = """### Instruction:
다음 부동산 임대차 계약 특약 조항을 분석하여 불공정 여부를 판단하세요.

[판단 기준]
- 유효: 법적으로 문제없고 양측에 공정한 조항
- 주의: 법적 문제는 없으나 임차인에게 불리하거나 주의가 필요한 조항
- 부당: 약관규제법·주택임대차보호법 위반으로 무효 가능성이 있는 조항

### Input:
$article$ragSection

### Response:
"""
                    val result = llamaWrapper.generate(prompt, 400)
                    val parsed = RiskAnalyzer.parse(result)

                    when (parsed.verdict) {
                        "부당" -> budanCnt++
                        "주의" -> juuiCnt++
                        "유효" -> yuhyoCnt++
                    }

                    val refHeader = buildString {
                        if (retrieved.laws.isNotEmpty()) {
                            append("📚 관련 법령\n")
                            retrieved.laws.forEach { append("  • ${it.title}\n") }
                        }
                        if (retrieved.cases.isNotEmpty()) {
                            append("⚖️ 관련 판례\n")
                            retrieved.cases.take(1).forEach { c ->
                                append("  • ${c.id}: ${c.summary.firstOrNull()?.take(50) ?: ""}\n")
                            }
                        }
                    }.trim()

                    val updated = ClauseResult(
                        index = i, clauseText = article, refHeader = refHeader,
                        analysisText = result, verdict = parsed.verdict,
                        analysis = parsed.analysis, basis = parsed.basis,
                        suggestion = parsed.suggestion, isLoading = false,
                        searchResult = retrieved
                    )

                    val bounds = articleBoundsList.getOrElse(i) { emptyList() }
                    if (bounds.isNotEmpty()) {
                        runOnUiThread {
                            contractImageView.addOrUpdateOverlay(ContractImageView.Overlay(
                                rects = bounds, color = RiskAnalyzer.verdictColor(parsed.verdict),
                                articleIndex = i, verdict = parsed.verdict
                            ))
                            tvImageStatus.text = "${i + 1}/${articles.size}개 분석 완료"
                        }
                    }

                    // 조항 간 쿨다운 (발열 완화)
                    if (i < articles.lastIndex) Thread.sleep(400)

                    runOnUiThread {
                        clauseAdapter.updateItem(i, updated)
                        updateTabCounts()

                        if (i == articles.lastIndex) {
                            progressBar.visibility = View.GONE
                            btnCapture.isEnabled = true; btnGallery.isEnabled = true
                            tvStatus.text = "✅ AI 준비 완료  ·  계약서를 촬영하세요"
                            updateAnalyzeButton()

                            if (articleBoundsList.isNotEmpty()) {
                                progressBarImage.visibility = View.GONE
                                tvImageStatus.text = buildString {
                                    if (budanCnt > 0) append("⛔ 부당 ${budanCnt}건  ")
                                    if (juuiCnt  > 0) append("⚠️ 주의 ${juuiCnt}건  ")
                                    if (yuhyoCnt > 0) append("✅ 유효 ${yuhyoCnt}건")
                                }.trim().ifEmpty { "분석 완료 — 조항을 탭하세요" }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    progressBar.visibility = View.GONE
                    progressBarImage.visibility = View.GONE
                    btnCapture.isEnabled = true; btnGallery.isEnabled = true
                    tvStatus.text = "오류 발생 — 다시 촬영하세요"
                    updateAnalyzeButton()
                }
            }
        }
    }

    // ══════════════════════════════════════════════════════════════
    // 조항 분리
    // ══════════════════════════════════════════════════════════════

    private fun splitIntoArticles(text: String): List<String> {
        val corrected = correctOcrErrors(text)
            .replace(REGEX_OCR_FIX_1, "제$1조")
            .replace(REGEX_OCR_FIX_2, "제$1조")

        val results = mutableListOf<String>()

        // 특약사항 섹션 별도 추출 (최우선)
        results.addAll(extractSpecialConditions(corrected))

        // 표준 조항 분리 (특약사항 섹션 이전 텍스트 대상)
        val mainText = splitBeforeSpecialConditions(corrected)
        for (pattern in ARTICLE_PATTERNS) {
            val matches = pattern.findAll(mainText).toList()
            if (matches.size >= 2) {
                matches.indices.mapNotNullTo(results) { i ->
                    val start = matches[i].range.first
                    val end   = if (i + 1 < matches.size) matches[i + 1].range.first else mainText.length
                    mainText.substring(start, end).trim().takeIf { it.length > 15 }
                }
                break
            }
        }

        // 조항을 전혀 못 찾은 경우 — 전체를 하나로
        if (results.isEmpty()) {
            return listOf(corrected.trim()).filter { it.length > 15 }
        }
        return results.distinctBy { it.take(30) }
    }

    /** 특약사항 키워드 이후 텍스트를 개별 조항으로 분리 */
    private fun extractSpecialConditions(text: String): List<String> {
        val match = REGEX_SPECIAL_CONDITIONS.find(text) ?: return emptyList()
        val raw = text.substring(match.range.first).trim()
        if (raw.length < 15) return emptyList()
        // 행 시작 글머리 기호(•·▪▸►) 제거 → 제N조 패턴이 행 시작에서 매칭되도록
        val section = raw.replace(Regex("(?m)^[ \t]*[•·▪▸►][ \t]*"), "")

        // 특약 내용이 번호로 구분된 경우 분리
        for (pattern in ARTICLE_PATTERNS) {
            val matches = pattern.findAll(section).toList()
            if (matches.size >= 2) {
                return matches.indices.mapNotNull { i ->
                    val start = matches[i].range.first
                    val end   = if (i + 1 < matches.size) matches[i + 1].range.first else section.length
                    section.substring(start, end).trim().takeIf { it.length > 15 }
                }
            }
        }
        // 번호 구분 없으면 문장 단위로 분리 (마침표/줄바꿈 기준)
        val sentences = section.split(Regex("(?<=[.。])|\\n{2,}"))
            .map { it.trim() }
            .filter { it.length > 15 && it.count { c -> c in '가'..'힣' } >= 5 }
        return if (sentences.size > 1) sentences else listOf(section.take(2000).trim())
    }

    /** 특약사항 이전 텍스트만 반환 */
    private fun splitBeforeSpecialConditions(text: String): String {
        val idx = REGEX_SPECIAL_CONDITIONS.find(text)?.range?.first ?: return text
        return text.substring(0, idx)
    }

    /**
     * 2단(컬럼) 레이아웃 감지 후 정렬:
     * X 좌표 분포에서 가장 큰 간격이 전체 폭의 25% 이상이면 2단 문서로 판단하여
     * 왼쪽 컬럼 전체(위→아래) → 오른쪽 컬럼 전체(위→아래) 순으로 정렬.
     * 단일 컬럼이면 기본 (Y, X) 정렬 적용.
     */
    private fun detectColumnsAndSort(
        blocks: List<com.google.mlkit.vision.text.Text.TextBlock>
    ): List<com.google.mlkit.vision.text.Text.TextBlock> {
        if (blocks.size < 4) return blocks.sortedWith(
            compareBy({ it.boundingBox?.top ?: 0 }, { it.boundingBox?.left ?: 0 })
        )
        val centerXs = blocks.map { b -> b.boundingBox?.let { (it.left + it.right) / 2 } ?: 0 }.sorted()
        val maxGapIdx = (0 until centerXs.size - 1).maxByOrNull { centerXs[it + 1] - centerXs[it] } ?: 0
        val gapSize   = centerXs[maxGapIdx + 1] - centerXs[maxGapIdx]
        val totalRange = centerXs.last() - centerXs.first()
        return if (totalRange > 0 && gapSize >= totalRange * 0.25f) {
            val threshold = (centerXs[maxGapIdx] + centerXs[maxGapIdx + 1]) / 2
            val left  = blocks.filter { (it.boundingBox?.let { r -> (r.left + r.right) / 2 } ?: 0) <= threshold }
                .sortedBy { it.boundingBox?.top ?: 0 }
            val right = blocks.filter { (it.boundingBox?.let { r -> (r.left + r.right) / 2 } ?: 0) >  threshold }
                .sortedBy { it.boundingBox?.top ?: 0 }
            left + right
        } else {
            blocks.sortedWith(compareBy({ it.boundingBox?.top ?: 0 }, { it.boundingBox?.left ?: 0 }))
        }
    }

    /** OCR 블록이 계약 조항 내용인지 판별 */
    private fun isContractContent(text: String): Boolean {
        val t = text.trim()
        if (t.length < 8) return false

        // 조항 번호 포함 → 무조건 포함
        if (REGEX_ARTICLE_NUM.containsMatchIn(t)) return true
        if (t.any { it in "①②③④⑤⑥⑦⑧⑨⑩⑪⑫⑬⑭⑮⑯⑰⑱⑲⑳" }) return true
        if (t.contains("특약")) return true

        // 순수 숫자/날짜/기호만 → 제외 (보증금 금액란, 날짜 입력란 등)
        if (t.matches(Regex("[\\d\\s년월일.,:원정~\\-/()\\[\\]㎡]+"))) return false

        // 서명·날인 블록 제외
        if (t.length < 25 && REGEX_SIGNATURE.containsMatchIn(t)) return false

        // 체크박스 항목만 있는 짧은 줄 제외
        if (t.length < 20 && t.startsWith("□")) return false

        // 한국어 15자 이상인 문장 → 계약 내용일 가능성 높음
        val koreanCount = t.count { it in '가'..'힣' }
        return koreanCount >= 15
    }

    // ══════════════════════════════════════════════════════════════
    // OCR 오류 교정
    // ══════════════════════════════════════════════════════════════

    private fun correctOcrErrors(text: String): String {
        var t = text
        OCR_CORRECTIONS.forEach { (wrong, right) -> t = t.replace(wrong, right) }
        return t
    }

    // ══════════════════════════════════════════════════════════════
    // 헬퍼
    // ══════════════════════════════════════════════════════════════

    private fun calcSampleSize(w: Int, h: Int, reqW: Int, reqH: Int): Int {
        var s = 1
        while (w / (s * 2) >= reqW && h / (s * 2) >= reqH) s *= 2
        return s
    }

    private fun applyExifRotation(bmp: Bitmap, orientation: Int): Bitmap {
        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90   -> 90f
            ExifInterface.ORIENTATION_ROTATE_180  -> 180f
            ExifInterface.ORIENTATION_ROTATE_270  -> 270f
            ExifInterface.ORIENTATION_TRANSVERSE  -> 90f
            ExifInterface.ORIENTATION_TRANSPOSE   -> 270f
            else -> return bmp
        }
        val m = Matrix().apply { postRotate(degrees) }
        val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        bmp.recycle()
        return rotated
    }

    private fun toast(msg: String, long: Boolean = false) =
        Toast.makeText(this, msg, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()

    private val Int.dp: Int get() = (this * resources.displayMetrics.density).toInt()

    companion object {
        private val REGEX_OCR_FIX_1  = Regex("지(\\d+)조")
        private val REGEX_OCR_FIX_2  = Regex("제(\\d+)Z")
        private val REGEX_ARTICLE_NUM = Regex("제\\s*\\d+\\s*조")
        private val REGEX_SIGNATURE   = Regex("[（(][\\s]*인[\\s]*[）)]|서명|날인")
        private val REGEX_SPECIAL_CONDITIONS = Regex(
            "특\\s*약\\s*사\\s*항|특\\s*약\\s*조\\s*항|[\\[【]\\s*특\\s*약"
        )
        // ── 부동산 계약서 OCR 오류 교정 사전 ────────────────────────
        // 패턴: 긴 단어 먼저 (짧은 단어가 먼저 오면 오교정 위험)
        private val OCR_CORRECTIONS = linkedMapOf(
            // ── 임대인 / 임차인 계열 (임 → 일·입·힘·링) ─────────────
            "일대차보호법" to "임대차보호법",
            "입대차보호법" to "임대차보호법",
            "일차주택보호법" to "임차주택보호법",
            "일대차계약" to "임대차계약",
            "입대차계약" to "임대차계약",
            "일차보증금" to "임차보증금",
            "입차보증금" to "임차보증금",
            "일차주택" to "임차주택",
            "입차주택" to "임차주택",
            "일대기간" to "임대기간",
            "입대기간" to "임대기간",
            "일대차기간" to "임대차기간",
            "입대차기간" to "임대차기간",
            "일대인이" to "임대인이",
            "입대인이" to "임대인이",
            "일차인이" to "임차인이",
            "입차인이" to "임차인이",
            "일대인은" to "임대인은",
            "입대인은" to "임대인은",
            "일차인은" to "임차인은",
            "입차인은" to "임차인은",
            "일대인의" to "임대인의",
            "입대인의" to "임대인의",
            "일차인의" to "임차인의",
            "입차인의" to "임차인의",
            "일대인과" to "임대인과",
            "입대인과" to "임대인과",
            "일차인과" to "임차인과",
            "입차인과" to "임차인과",
            "일대인을" to "임대인을",
            "입대인을" to "임대인을",
            "일차인을" to "임차인을",
            "입차인을" to "임차인을",
            "일대인에게" to "임대인에게",
            "입대인에게" to "임대인에게",
            "일차인에게" to "임차인에게",
            "입차인에게" to "임차인에게",
            "일대인이나" to "임대인이나",
            "입대인이나" to "임대인이나",
            "일차인이나" to "임차인이나",
            "입차인이나" to "임차인이나",
            "일대인" to "임대인",
            "입대인" to "임대인",
            "일차인" to "임차인",
            "입차인" to "임차인",
            "일대차" to "임대차",
            "입대차" to "임대차",
            // ── 계약 관련 ────────────────────────────────────────────
            "게약서" to "계약서",
            "게약금" to "계약금",
            "게약기간" to "계약기간",
            "게약내용" to "계약내용",
            "게약갱신" to "계약갱신",
            "게약해지" to "계약해지",
            "게약해제" to "계약해제",
            "게약조건" to "계약조건",
            "게약당사자" to "계약당사자",
            "게약" to "계약",
            // ── 보증금 관련 ─────────────────────────────────────────
            "보으금" to "보증금",
            "보즈금" to "보증금",
            "보증긍" to "보증금",
            "보징금" to "보증금",
            // ── 특약사항 관련 ────────────────────────────────────────
            "특역사항" to "특약사항",
            "특악사항" to "특약사항",
            "특역조항" to "특약조항",
            "특악조항" to "특약조항",
            "특역" to "특약",
            // ── 갱신 관련 ────────────────────────────────────────────
            "경신요구" to "갱신요구",
            "갱신요구권" to "갱신요구권",
            "경신청구" to "갱신청구",
            "경신계약" to "갱신계약",
            "경신거절" to "갱신거절",
            // ── 해지·해제 관련 ──────────────────────────────────────
            "해기" to "해지",
            "혜지" to "해지",
            "해재" to "해제",
            "혜제" to "해제",
            // ── 연체 관련 ────────────────────────────────────────────
            "연체료" to "연체료",
            "연체이자" to "연체이자",
            "연처" to "연체",
            // ── 수선·수리 관련 ──────────────────────────────────────
            "수전의무" to "수선의무",
            "수전비용" to "수선비용",
            "수전" to "수선",
            // ── 명도·퇴거 관련 ──────────────────────────────────────
            "명토" to "명도",
            "퇴거기한" to "퇴거기한",
            // ── 원상복구 관련 ────────────────────────────────────────
            "원상복귀" to "원상복구",
            "원상회복" to "원상복구",
            // ── 관리비 관련 ─────────────────────────────────────────
            "관리비를" to "관리비를",
            "관니비" to "관리비",
            // ── 확정일자 관련 ────────────────────────────────────────
            "확정일자를" to "확정일자를",
            "확정인자" to "확정일자",
            "확정닐자" to "확정일자",
            // ── 전입신고 관련 ────────────────────────────────────────
            "전입신고" to "전입신고",
            "전입신교" to "전입신고",
            // ── 기타 법률 용어 ──────────────────────────────────────
            "손해배상" to "손해배상",
            "손해배생" to "손해배상",
            "위약금" to "위약금",
            "위억금" to "위약금",
            "우선변제" to "우선변제",
            "공인중개사" to "공인중개사",
            "공인중게사" to "공인중개사",
            "주택임대차" to "주택임대차",
            "부동산" to "부동산",
            "부동상" to "부동산"
        )

        private val ARTICLE_PATTERNS = listOf(
            Regex("(?m)^\\s*제\\s*\\d+\\s*조"),
            Regex("(?m)^\\s*[①②③④⑤⑥⑦⑧⑨⑩⑪⑫⑬⑭⑮]"),
            Regex("(?m)^\\s*\\d+\\.\\s+[가-힣A-Za-z]"),
            Regex("(?m)^\\s*\\(\\d+\\)\\s+[가-힣A-Za-z]"),
            Regex("(?m)^\\s*[가나다라마바사아자차카타파하]\\.\\s+[가-힣]")
        )
    }

    // ══════════════════════════════════════════════════════════════
    // 권한 / 생명주기
    // ══════════════════════════════════════════════════════════════

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 100 && grantResults.isNotEmpty()
            && grantResults[0] == PackageManager.PERMISSION_GRANTED) startCamera()
        else tvStatus.text = "카메라 권한이 필요합니다."
    }

    override fun onDestroy() {
        super.onDestroy()
        pages.forEach { it.bitmap.recycle() }
        capturedBitmap?.recycle()
        if (isAiReady) llamaWrapper.freeModel()
        cameraExecutor.shutdown()
        textRecognizer.close()
    }
}
