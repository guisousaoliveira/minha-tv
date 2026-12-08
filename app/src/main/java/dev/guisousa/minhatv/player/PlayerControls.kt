package dev.guisousa.minhatv.player

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

/** Mesma escala das telas: a tela mede 1280 pontos de largura em qualquer TV. */
fun Context.ui(v: Float): Float {
    val m = resources.displayMetrics
    return v * maxOf(m.widthPixels, m.heightPixels) / 1280f
}
fun Context.ui(v: Int): Int = ui(v.toFloat()).toInt()
fun TextView.textSizeUi(sp: Float) = setTextSize(TypedValue.COMPLEX_UNIT_PX, context.ui(sp))

/** Ícones simples desenhados em código (sem emoji), que ficam pretos quando o botão está em foco. */
class IconDrawable(private val kind: Kind, private val sizePx: Int) : Drawable() {
    enum class Kind { PLAY, PAUSE, BACK10, FWD10, PREV, NEXT }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL }
    private var focused = false

    override fun getIntrinsicWidth() = sizePx
    override fun getIntrinsicHeight() = sizePx
    override fun isStateful() = true

    override fun onStateChange(state: IntArray): Boolean {
        val f = state.contains(android.R.attr.state_focused)
        if (f == focused) return false
        focused = f
        paint.color = if (f) Color.BLACK else Color.WHITE
        invalidateSelf()
        return true
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        val x = b.left.toFloat()
        val y = b.top.toFloat()
        val p = Path()
        fun tri(x0: Float, pointRight: Boolean, tw: Float) {
            if (pointRight) { p.moveTo(x0, y + h * 0.18f); p.lineTo(x0 + tw, y + h / 2); p.lineTo(x0, y + h * 0.82f) }
            else { p.moveTo(x0 + tw, y + h * 0.18f); p.lineTo(x0, y + h / 2); p.lineTo(x0 + tw, y + h * 0.82f) }
            p.close()
        }
        when (kind) {
            Kind.PLAY -> tri(x + w * 0.25f, true, w * 0.6f)
            Kind.PAUSE -> {
                canvas.drawRect(x + w * 0.22f, y + h * 0.18f, x + w * 0.42f, y + h * 0.82f, paint)
                canvas.drawRect(x + w * 0.58f, y + h * 0.18f, x + w * 0.78f, y + h * 0.82f, paint)
                return
            }
            Kind.BACK10 -> { tri(x + w * 0.08f, false, w * 0.42f); tri(x + w * 0.5f, false, w * 0.42f) }
            Kind.FWD10 -> { tri(x + w * 0.08f, true, w * 0.42f); tri(x + w * 0.5f, true, w * 0.42f) }
            Kind.PREV -> { canvas.drawRect(x + w * 0.12f, y + h * 0.18f, x + w * 0.24f, y + h * 0.82f, paint); tri(x + w * 0.26f, false, w * 0.6f) }
            Kind.NEXT -> { tri(x + w * 0.14f, true, w * 0.6f); canvas.drawRect(x + w * 0.76f, y + h * 0.18f, x + w * 0.88f, y + h * 0.82f, paint) }
        }
        canvas.drawPath(p, paint)
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** Barra de controles do player, no estilo da prévia: título em cima, tempo e botões embaixo. */
class PlayerControls(private val context: Context, root: FrameLayout) {

    private fun dp(v: Int) = context.ui(v)

    // mesma fonte (Inter) e mesmo estilo de vidro do resto do app; se a fonte falhar, fica a do sistema
    private val interBold: Typeface = runCatching { androidx.core.content.res.ResourcesCompat.getFont(context, dev.guisousa.minhatv.R.font.inter_bold) }.getOrNull() ?: Typeface.DEFAULT_BOLD
    private val interRegular: Typeface = runCatching { androidx.core.content.res.ResourcesCompat.getFont(context, dev.guisousa.minhatv.R.font.inter_regular) }.getOrNull() ?: Typeface.DEFAULT
    private fun glass(radius: Float, fill: Int = 0xC2111216.toInt(), stroke: Int = 0x33FFFFFF) =
        GradientDrawable().apply { setColor(fill); setStroke(dp(1), stroke); cornerRadius = radius }

    val top: LinearLayout
    val bottom: LinearLayout
    val kicker: TextView
    val title: TextView
    val epgLine: TextView
    val timeRow: LinearLayout
    val position: TextView
    val duration: TextView
    val progress: ProgressBar
    /** "Ir para 1:02:30", em cima da barra de tempo enquanto ◀▶ escolhem o ponto. */
    val seekLabel: TextView
    val buttons: LinearLayout

    var visible = false
        private set

    init {
        top = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xD9000000.toInt(), 0x00000000))
            setPadding(dp(48), dp(32), dp(360), dp(56))
            visibility = View.GONE
        }
        kicker = label(13f, 0xFFA3A3A3.toInt())
        title = label(24f, Color.WHITE, bold = true)
        epgLine = label(15f, 0xFFD4D4D4.toInt())
        top.addView(kicker); top.addView(title); top.addView(epgLine)
        root.addView(top, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))

        bottom = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xE6000000.toInt(), 0x00000000))
            setPadding(dp(48), dp(64), dp(48), dp(32))
            visibility = View.GONE
        }
        seekLabel = label(16f, Color.BLACK, bold = true).apply {
            background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(999).toFloat() }
            setPadding(dp(12), dp(4), dp(12), dp(4))
            visibility = View.INVISIBLE
        }
        bottom.addView(seekLabel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) })
        // a barra de tempo recebe foco (filme/episódio): ◀▶ escolhem o ponto e OK pula
        timeRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), glass(dp(999).toFloat(), fill = 0x26FFFFFF))
                addState(intArrayOf(), GradientDrawable().apply { setColor(0x00000000) })
            }
        }
        position = label(13f, 0xFFA3A3A3.toInt())
        duration = label(13f, 0xFFA3A3A3.toInt())
        progress = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            progressTintList = ColorStateList.valueOf(Color.WHITE)
            progressBackgroundTintList = ColorStateList.valueOf(0x55FFFFFF)
        }
        timeRow.addView(position)
        timeRow.addView(progress, LinearLayout.LayoutParams(0, dp(6), 1f).apply { setMargins(dp(14), 0, dp(14), 0) })
        timeRow.addView(duration)
        // em foco: barra mais grossa e tempo em branco, para ver que dá para mexer
        timeRow.setOnFocusChangeListener { _, has ->
            progress.layoutParams = (progress.layoutParams as LinearLayout.LayoutParams).apply { height = if (has) dp(10) else dp(6) }
            position.setTextColor(if (has) Color.WHITE else 0xFFA3A3A3.toInt())
            duration.setTextColor(if (has) Color.WHITE else 0xFFA3A3A3.toInt())
        }
        bottom.addView(timeRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })

        buttons = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        bottom.addView(buttons)
        root.addView(bottom, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
    }

    private fun label(sp: Float, color: Int, bold: Boolean = false) = TextView(context).apply {
        setTextColor(color)
        textSizeUi(sp)
        typeface = if (bold) interBold else interRegular
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
    }

    private fun bg(round: Boolean): StateListDrawable {
        // todos em pílula, como no celular: vidro escuro com borda fina; em foco, branco
        val r = dp(999).toFloat()
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = r })
            addState(intArrayOf(), glass(r))
        }
    }

    private val textColors = ColorStateList(
        arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()),
        intArrayOf(Color.BLACK, Color.WHITE),
    )

    /** Botão redondo só com ícone. */
    fun iconButton(kind: IconDrawable.Kind, description: String, onClick: () -> Unit): TextView = TextView(context).apply {
        background = bg(round = true)
        isFocusable = true
        isClickable = true
        contentDescription = description
        gravity = Gravity.CENTER
        setCompoundDrawables(IconDrawable(kind, dp(20)).also { it.setBounds(0, 0, dp(20), dp(20)) }, null, null, null)
        setPadding(dp(16), dp(16), dp(16), dp(16))
        setOnClickListener { onClick() }
    }

    /** Botão com texto. */
    fun textButton(text: String, onClick: () -> Unit): TextView = TextView(context).apply {
        background = bg(round = false)
        isFocusable = true
        isClickable = true
        this.text = text
        setTextColor(textColors)
        textSizeUi(15f)
        typeface = interBold
        maxLines = 1
        setPadding(dp(22), dp(12), dp(22), dp(12))
        setOnClickListener { onClick() }
        // cor do texto trocada na mão: em algumas TVs a lista de cores por estado não era aplicada
        // e o botão em foco ficava branco com texto branco
        setTextColor(Color.WHITE)
        setOnFocusChangeListener { _, has -> setTextColor(if (has) Color.BLACK else Color.WHITE) }
    }

    fun setButtons(left: List<View>, right: List<View>) {
        buttons.removeAllViews()
        left.forEach { buttons.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(12) }) }
        buttons.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        right.forEach { buttons.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(10) }) }
    }

    /** Mostra "Ir para ..." em cima do ponto [frac] (0..1) da barra. */
    fun showSeekLabel(text: String, frac: Float) {
        seekLabel.text = text
        seekLabel.visibility = View.VISIBLE
        seekLabel.post {
            val x = progress.left + frac.coerceIn(0f, 1f) * progress.width - seekLabel.width / 2f
            seekLabel.translationX = x.coerceIn(0f, (timeRow.width - seekLabel.width).toFloat().coerceAtLeast(0f))
        }
    }

    fun hideSeekLabel() {
        if (seekLabel.visibility == View.VISIBLE) seekLabel.visibility = View.INVISIBLE
    }

    fun show(focus: View?) {
        top.visibility = View.VISIBLE
        bottom.visibility = View.VISIBLE
        if (!visible) focus?.requestFocus()
        visible = true
    }

    fun hide() {
        top.visibility = View.GONE
        bottom.visibility = View.GONE
        visible = false
    }

    // ---------- Painel de escolhas (legendas, áudio, fonte, canais...) ----------

    data class Choice(val label: String, val detail: String? = null, val selected: Boolean = false)

    private val panel = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        // painel lateral como cartão de vidro com cantos redondos, solto da borda
        background = glass(dp(20).toFloat(), fill = 0xF0111216.toInt())
        setPadding(dp(20), dp(28), dp(20), dp(20))
        visibility = View.GONE
    }
    private val panelTitle = label(20f, Color.WHITE, bold = true).apply { setPadding(dp(12), 0, dp(12), dp(16)) }
    private val panelList = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val panelScroll = android.widget.ScrollView(context).apply { isVerticalScrollBarEnabled = false; addView(panelList) }
    var panelVisible = false
        private set
    private var onPanelClosed: (() -> Unit)? = null

    init {
        panel.addView(panelTitle)
        panel.addView(panelScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(panel, FrameLayout.LayoutParams(dp(420), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END).apply { setMargins(dp(24), dp(24), dp(24), dp(24)) })
    }

    private val dimOnFocus = ColorStateList(
        arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()),
        intArrayOf(0xFF404040.toInt(), 0xFFA3A3A3.toInt()),
    )

    /** Abre o painel do lado direito. O foco começa no item escolhido agora. [onClosed] só roda se fechar com VOLTAR. */
    fun showPanel(title: String, items: List<Choice>, onClosed: (() -> Unit)? = null, onPick: (Int) -> Unit) {
        panelTitle.text = title
        panelList.removeAllViews()
        var focusView: View? = null
        items.forEachIndexed { i, c ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(12).toFloat() })
                    addState(intArrayOf(), GradientDrawable().apply { setColor(if (c.selected) 0x1FFFFFFF else 0x00000000); cornerRadius = dp(12).toFloat() })
                }
                isFocusable = true
                isClickable = true
                setPadding(dp(14), dp(11), dp(14), dp(11))
                setOnClickListener { onPanelClosed = null; hidePanel(); onPick(i) }
            }
            val main = label(16f, Color.WHITE, bold = c.selected).apply { text = c.label }
            val sub = c.detail?.let { d -> label(13f, 0xFFA3A3A3.toInt()).apply { text = d } }
            row.addView(main)
            sub?.let { row.addView(it) }
            // em foco: fundo branco, texto preto
            row.setOnFocusChangeListener { _, has ->
                main.setTextColor(if (has) Color.BLACK else Color.WHITE)
                sub?.setTextColor(if (has) 0xFF404040.toInt() else 0xFFA3A3A3.toInt())
            }
            panelList.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(4) })
            if (c.selected && focusView == null) focusView = row
        }
        onPanelClosed = onClosed
        panel.visibility = View.VISIBLE
        panelVisible = true
        hide()
        (focusView ?: panelList.getChildAt(0))?.let { v -> v.requestFocus(); panelScroll.post { panelScroll.scrollTo(0, (v.top - dp(120)).coerceAtLeast(0)) } }
    }

    fun hidePanel() {
        panel.visibility = View.GONE
        panelVisible = false
        onPanelClosed?.invoke()
        onPanelClosed = null
    }
}
