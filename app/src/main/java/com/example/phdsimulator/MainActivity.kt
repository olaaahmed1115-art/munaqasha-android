package com.example.phdsimulator

import android.app.Activity
import android.graphics.Color
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * PhD journey simulation — single-screen Android client.
 *
 * Flow:
 *  1. Start screen with 3 options (suggest a topic / enter my own title / demo topic)
 *     -> POST /api/init-topic
 *  2. Six sequential steps, each one button press:
 *     registration -> proposal -> chapters -> pre-defense -> defense -> verdict
 *     The `thesisConstitution` object returned by each step is kept in memory
 *     and sent to the next step (the backend is stateless).
 *  3. Agent messages are shown as a live chat; step 6 shows the verdict card.
 */
class MainActivity : Activity() {

    private val executor = Executors.newSingleThreadExecutor()

    private lateinit var messagesContainer: LinearLayout
    private lateinit var messagesScroll: ScrollView
    private lateinit var actionPanel: LinearLayout
    private lateinit var statusText: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var stepIndicator: TextView

    /** Central state object passed between steps. */
    private var thesisConstitution: JSONObject? = null

    /** Index into [steps] of the next step to run; -1 while choosing a topic. */
    private var nextStepIndex = -1

    private data class Step(val path: String, val buttonLabel: String, val description: String)

    /** App palette (light/dark) exactly as specified for Munaqasha. */
    private data class Palette(
        val primary: Int, val onPrimary: Int, val secondary: Int, val onSecondary: Int,
        val background: Int, val surface: Int, val surfaceVariant: Int, val outline: Int,
        val onSurface: Int, val onSurfaceVariant: Int, val dark: Boolean
    )

    private lateinit var palette: Palette

    private fun resolvePalette(): Palette {
        val dark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        fun c(hex: String) = Color.parseColor(hex)
        return if (dark) Palette(
            c("#60A5FA"), c("#0F172A"), c("#FBBF24"), c("#0F172A"),
            c("#0F172A"), c("#1E293B"), c("#334155"), c("#334155"),
            c("#F8FAFC"), c("#94A3B8"), true
        ) else Palette(
            c("#1E3A8A"), c("#FFFFFF"), c("#D97706"), c("#FFFFFF"),
            c("#F8FAFC"), c("#FFFFFF"), c("#F1F5F9"), c("#E2E8F0"),
            c("#0F172A"), c("#475569"), false
        )
    }

    /** Agent badge + bubble container colors (light/dark) per specification. */
    private fun agentStyle(agentName: String): Pair<Int, Int> {
        fun c(hex: String) = Color.parseColor(hex)
        return when {
            agentName.contains("Candidate") ->
                c("#2563EB") to c(if (palette.dark) "#1E3A8A" else "#EFF6FF")
            agentName.contains("Supervisor") ->
                c("#7C3AED") to c(if (palette.dark) "#4C1D95" else "#F5F3FF")
            agentName.contains("Examiner") ->
                c("#D97706") to c(if (palette.dark) "#78350F" else "#FFFBEB")
            agentName.contains("Adjudicator") || agentName.contains("Judge") ->
                c("#059669") to c(if (palette.dark) "#064E3B" else "#ECFDF5")
            else ->
                c("#6B7280") to c(if (palette.dark) "#374151" else "#F3F4F6")
        }
    }

    private val steps = listOf(
        Step("/api/step1-registration", "الخطوة 1: تسجيل الموضوع واعتماده",
            "الطالب يبرر الفجوة والجدة، والمشرف يعتمد العنوان نهائيًا."),
        Step("/api/step2-proposal", "الخطوة 2: بناء الخطة البحثية",
            "الطالب يكتب الخطة بعناصرها الثمانية، والمشرف ينقدها، ثم تُعدَّل."),
        Step("/api/step3-chapters", "الخطوة 3: كتابة فصول الرسالة",
            "الأدبيات، المنهجية، النتائج بأرقام حقيقية، والخاتمة — ثم مراجعة المشرف."),
        Step("/api/step4-pre-defense", "الخطوة 4: ما قبل المناقشة",
            "المناقش يفحص الرسالة ويصدر تقرير الصلاحية ويجهز 6 أسئلة سرية."),
        Step("/api/step5-defense", "الخطوة 5: جلسة المناقشة الحية",
            "عرض الطالب، الأسئلة الستة وإجاباتها، ثم سؤال ارتجالي."),
        Step("/api/step6-verdict", "الخطوة 6: التقييم والحكم النهائي",
            "تقييم برمجي من 40 + تقييم المحكّم المستقل من 60 = الدرجة من 100.")
    )

    // ------------------------------------------------------------------ UI

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        palette = resolvePalette()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(palette.background)
        }

        // Header
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.primary)
            setPadding(dp(16), dp(18), dp(16), dp(14))
            addView(textView("Munaqasha", 26f, palette.onPrimary, bold = true))
            addView(textView("مناقشة — محاكاة رحلة الدكتوراه", 16f, palette.onPrimary, bold = true))
            addView(textView(
                "نظام متعدد الوكلاء: طالب، مشرف، مناقش، محكّم — من اختيار الموضوع حتى الحكم النهائي",
                13f, palette.onPrimary
            ))
            stepIndicator = textView("اختر طريقة البدء", 13f, palette.secondary, bold = true)
                .apply { setPadding(0, dp(8), 0, 0) }
            addView(stepIndicator)
        })

        // Status + progress
        statusText = textView("", 14f, palette.onSurfaceVariant).apply {
            setPadding(dp(16), dp(8), dp(16), 0)
            visibility = View.GONE
        }
        root.addView(statusText)
        progressBar = ProgressBar(this).apply { visibility = View.GONE }
        root.addView(progressBar)

        // Chat area
        messagesContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        messagesScroll = ScrollView(this).apply {
            addView(messagesContainer)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        root.addView(messagesScroll)

        // Bottom action panel (rebuilt per stage)
        actionPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.surface)
            setPadding(dp(16), dp(12), dp(16), dp(16))
        }
        root.addView(actionPanel)

        setContentView(root)
        showStartOptions()
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    // ------------------------------------------------------- start screen

    private fun showStartOptions() {
        nextStepIndex = -1
        thesisConstitution = null
        stepIndicator.text = "اختر طريقة البدء"
        actionPanel.removeAllViews()
        actionPanel.addView(textView("ابدأ باختيار الموضوع بإحدى الطرق الثلاث:", 16f,
            palette.onSurface, bold = true))

        actionPanel.addView(optionButton(
            "1) العرض التجريبي",
            "تحليل بيبليومتري للإنتاج الفكري العربي في تطبيقات الذكاء الاصطناعي التوليدي بالمكتبات الجامعية 2020–2025."
        ) {
            runRequest("جارٍ تجهيز العرض التجريبي…") {
                ApiClient.post("/api/init-topic", JSONObject().put("mode", "demo"))
            }
        })

        actionPanel.addView(optionButton(
            "2) إرسال كلمات مفتاحية",
            "اختر التخصص الفرعي وأرسل كلمات مفتاحية، وسيقترح النظام 3 عناوين بناءً على فجوة بحثية حقيقية."
        ) { showSuggestForm() })

        actionPanel.addView(optionButton(
            "3) تحديد عنوان محدد",
            "اكتب عنوانك، وسيتم فحص جدّته مقابل أقرب الدراسات السابقة."
        ) { showCustomTitleForm() })
    }

    private fun showSuggestForm() {
        actionPanel.removeAllViews()
        actionPanel.addView(textView("التخصص الفرعي:", 15f, palette.onSurface, bold = true))

        val subfieldSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf("المكتبات", "الوثائق", "المعلومات")
            )
        }
        actionPanel.addView(subfieldSpinner)

        val keywordsInput = EditText(this).apply {
            hint = "كلمات مفتاحية (اختياري) — مثال: الذكاء الاصطناعي التوليدي"
            setSingleLine(false)
        }
        actionPanel.addView(keywordsInput)

        actionPanel.addView(primaryButton("ابحث واقترح 3 عناوين") {
            val body = JSONObject()
                .put("mode", "suggest")
                .put("subfield", subfieldSpinner.selectedItem.toString())
                .put("keywords", keywordsInput.text.toString().trim())
            runRequest("جارٍ البحث في OpenAlex وCrossref واقتراح العناوين…") {
                ApiClient.post("/api/init-topic", body)
            }
        })
        actionPanel.addView(backButton())
    }

    private fun showCustomTitleForm() {
        actionPanel.removeAllViews()
        actionPanel.addView(textView("اكتب عنوان البحث:", 15f, palette.onSurface, bold = true))

        val titleInput = EditText(this).apply {
            hint = "عنوان الرسالة المقترح"
            setSingleLine(false)
            minLines = 2
        }
        actionPanel.addView(titleInput)

        actionPanel.addView(primaryButton("افحص جدّة العنوان") {
            val title = titleInput.text.toString().trim()
            if (title.isEmpty()) {
                showStatus("اكتب العنوان أولًا.")
                return@primaryButton
            }
            val body = JSONObject().put("mode", "custom").put("title", title)
            runRequest("جارٍ فحص العنوان مقابل أقرب الدراسات السابقة…") {
                ApiClient.post("/api/init-topic", body)
            }
        })
        actionPanel.addView(backButton())
    }

    /** After suggest mode: let the user pick one of the 3 proposed titles. */
    private fun showSuggestedTitles(titles: JSONArray) {
        actionPanel.removeAllViews()
        actionPanel.addView(textView("اختر عنوانًا لبدء التسجيل:", 16f,
            palette.onSurface, bold = true))
        for (i in 0 until titles.length()) {
            val item = titles.optJSONObject(i) ?: continue
            val title = item.optString("title")
            val rationale = item.optString("rationale")
            actionPanel.addView(optionButton(title, rationale) {
                thesisConstitution?.put("title", title)
                addSystemMessage("تم اختيار العنوان:\n$title")
                nextStepIndex = 0
                showNextStepPanel()
            })
        }
        actionPanel.addView(backButton())
    }

    // ------------------------------------------------------------ steps

    private fun showNextStepPanel() {
        actionPanel.removeAllViews()
        if (nextStepIndex >= steps.size) {
            stepIndicator.text = "اكتملت المحاكاة"
            actionPanel.addView(primaryButton("بدء محاكاة جديدة") {
                messagesContainer.removeAllViews()
                showStartOptions()
            })
            return
        }
        val step = steps[nextStepIndex]
        stepIndicator.text = "الخطوة ${nextStepIndex + 1} من ${steps.size}"
        actionPanel.addView(textView(step.description, 14f, palette.onSurfaceVariant))
        actionPanel.addView(primaryButton(step.buttonLabel) {
            val constitution = thesisConstitution
            if (constitution == null) {
                showStatus("لا توجد حالة محفوظة؛ ابدأ من اختيار الموضوع.")
                return@primaryButton
            }
            val body = JSONObject().put("thesisConstitution", constitution)
            runRequest("الوكلاء يعملون الآن… قد تستغرق الخطوة دقيقة تقريبًا.") {
                ApiClient.post(step.path, body)
            }
        })
    }

    /**
     * Run one API call on a background thread, then apply its result:
     * append agent messages, save the updated thesisConstitution, and
     * advance the flow (suggested titles / next step / verdict card).
     */
    private fun runRequest(loadingMessage: String, call: () -> JSONObject) {
        setLoading(true, loadingMessage)
        executor.execute {
            try {
                val response = call()
                runOnUiThread {
                    setLoading(false, null)
                    handleResponse(response)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    setLoading(false, null)
                    showStatus("⚠️ ${e.message ?: "حدث خطأ غير متوقع."}\nيمكنك إعادة المحاولة من نفس الزر.")
                }
            }
        }
    }

    private fun handleResponse(response: JSONObject) {
        appendMessages(response.optJSONArray("messages"))
        response.optJSONObject("thesisConstitution")?.let { thesisConstitution = it }

        val suggested = response.optJSONArray("suggestedTitles")
        val verdict = response.optJSONObject("verdictCard")

        when {
            suggested != null && suggested.length() > 0 -> showSuggestedTitles(suggested)
            verdict != null -> {
                showVerdictCard(verdict)
                nextStepIndex = steps.size
                showNextStepPanel()
            }
            nextStepIndex == -1 -> {
                // init-topic finished (custom / demo): move to step 1.
                nextStepIndex = 0
                showNextStepPanel()
            }
            else -> {
                nextStepIndex += 1
                showNextStepPanel()
            }
        }
        scrollToBottom()
    }

    // ---------------------------------------------------------- rendering

    private fun appendMessages(messages: JSONArray?) {
        if (messages == null) return
        for (i in 0 until messages.length()) {
            val message = messages.optJSONObject(i) ?: continue
            addMessageBubble(
                agentName = message.optString("agentName", "Agent"),
                modelUsed = message.optString("modelUsed", ""),
                roleColor = parseColorOrDefault(message.optString("roleColor", "#6B7280")),
                content = message.optString("content", "")
            )
        }
    }

    private fun addMessageBubble(agentName: String, modelUsed: String, roleColor: Int, content: String) {
        val (badgeColor, containerColor) = agentStyle(agentName)
        val displayName = if (agentName.contains("Adjudicator")) "The Adjudicator" else agentName
        val bubble = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBackground(containerColor, badgeColor)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 0, 0, dp(10)) }
        }
        bubble.addView(textView(displayName, 15f, badgeColor, bold = true))
        if (modelUsed.isNotBlank() && modelUsed != "null") {
            bubble.addView(textView(modelUsed, 11f, palette.onSurfaceVariant))
        }
        bubble.addView(textView(content, 15f, palette.onSurface).apply {
            setPadding(0, dp(6), 0, 0)
            setLineSpacing(0f, 1.25f)
            setTextIsSelectable(true)
        })
        messagesContainer.addView(bubble)
    }

    private fun addSystemMessage(content: String) {
        addMessageBubble("System", "", Color.parseColor("#6B7280"), content)
        scrollToBottom()
    }

    private fun showVerdictCard(verdict: JSONObject) {
        val breakdown = verdict.optJSONObject("breakdown")
        val programmatic = breakdown?.optJSONObject("programmatic")
        val judge = breakdown?.optJSONObject("judge")
        val criteria = judge?.optJSONObject("criteria")
        val amendments = verdict.optJSONArray("amendments")

        val text = StringBuilder()
        text.append("🏆 بطاقة الحكم النهائي\n\n")
        text.append("العنوان: ${verdict.optString("title")}\n")
        text.append("القرار: ${verdict.optString("decision")}\n")
        text.append("الدرجة النهائية: ${verdict.optDouble("finalScore")} / 100\n\n")
        text.append("التقييم البرمجي: ${programmatic?.optDouble("total")} / 40\n")
        text.append("تقييم المحكّم: ${judge?.optDouble("total")} / 60\n")

        if (criteria != null) {
            val keys = listOf("originality", "methodology", "literatureDepth", "resultsStrength", "defense")
            for (key in keys) {
                val criterion = criteria.optJSONObject(key) ?: continue
                text.append("- ${criterion.optString("labelAr")}: " +
                    "${criterion.optDouble("score")} / ${criterion.optInt("max")}\n")
            }
        }
        if (amendments != null && amendments.length() > 0) {
            text.append("\nالتعديلات المطلوبة:\n")
            for (i in 0 until amendments.length()) {
                val amendment = amendments.optJSONObject(i)
                text.append("${amendment?.optInt("number", i + 1)}. ${amendment?.optString("text")}\n")
            }
        }

        val decision = verdict.optString("decision")
        val (verdictBg, verdictText, verdictBorder) = when {
            decision.contains("إعادة") ->
                Triple(Color.parseColor("#FEF2F2"), Color.parseColor("#991B1B"), Color.parseColor("#FECACA"))
            decision.contains("تعديلات") ->
                Triple(Color.parseColor("#FFFBEB"), Color.parseColor("#92400E"), Color.parseColor("#FDE68A"))
            else ->
                Triple(Color.parseColor("#ECFDF5"), Color.parseColor("#065F46"), Color.parseColor("#A7F3D0"))
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBackground(verdictBg, verdictBorder)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 0, 0, dp(10)) }
        }
        card.addView(textView(text.toString().trim(), 16f, verdictText).apply {
            setLineSpacing(0f, 1.3f)
            setTextIsSelectable(true)
        })
        messagesContainer.addView(card)
    }

    // ------------------------------------------------------------ helpers

    private fun setLoading(loading: Boolean, message: String?) {
        progressBar.visibility = if (loading) View.VISIBLE else View.GONE
        if (loading && message != null) showStatus(message)
        if (!loading) statusText.visibility = View.GONE
        setPanelEnabled(!loading)
    }

    private fun setPanelEnabled(enabled: Boolean) {
        for (i in 0 until actionPanel.childCount) {
            actionPanel.getChildAt(i).isEnabled = enabled
        }
    }

    private fun showStatus(message: String) {
        statusText.text = message
        statusText.visibility = View.VISIBLE
    }

    private fun scrollToBottom() {
        messagesScroll.post { messagesScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun optionButton(title: String, subtitle: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = if (subtitle.isBlank()) title else "$title\n$subtitle"
            isAllCaps = false
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            textSize = 15f
            setTextColor(palette.onSurface)
            background = roundedBackground(palette.surfaceVariant, palette.outline)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, dp(10), 0, 0) }
            setOnClickListener { onClick() }
        }
    }

    private fun primaryButton(label: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 16f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(palette.onPrimary)
            background = roundedBackground(palette.primary, palette.primary)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, dp(12), 0, 0) }
            setOnClickListener { onClick() }
        }
    }

    private fun backButton(): Button {
        return Button(this).apply {
            text = "رجوع لخيارات البدء"
            isAllCaps = false
            setOnClickListener { showStartOptions() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, dp(8), 0, 0) }
        }
    }

    private fun textView(text: String, sizeSp: Float, color: Int, bold: Boolean = false): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = sizeSp
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }
    }

    private fun roundedBackground(fill: Int, stroke: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(12).toFloat()
            setColor(fill)
            setStroke(dp(1), stroke)
        }
    }

    private fun parseColorOrDefault(value: String): Int {
        return try {
            Color.parseColor(value)
        } catch (e: Exception) {
            Color.parseColor("#6B7280")
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
