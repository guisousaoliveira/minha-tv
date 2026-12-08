package dev.guisousa.minhatv.player

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.PathParser
import dev.guisousa.minhatv.ui.Lucide

/** Mesma escala das telas: a tela mede 1280 pontos de largura em qualquer TV. */
fun Context.ui(v: Float): Float {
    val m = resources.displayMetrics
    return v * maxOf(m.widthPixels, m.heightPixels) / 1280f
}
fun Context.ui(v: Int): Int = ui(v.toFloat()).toInt()
fun TextView.textSizeUi(sp: Float) = setTextSize(TypedValue.COMPLEX_UNIT_PX, context.ui(sp))

/** Cores do visual W4 (as mesmas do W4.kt das telas), em Int porque o player é feito de Views. */
internal object W4c {
    const val Action = 0xFFF5F5F7.toInt()
    const val OnAction = 0xFF0B0B0E.toInt()
    const val Brand = 0xFF00E5FF.toInt()
    const val Glass = 0xC2111216.toInt()
    const val GlassSolid = 0xF2111216.toInt()
    const val Border = 0x14FFFFFF
    const val BorderStrong = 0x29FFFFFF
    const val Text = 0xFFF5F5F7.toInt()
    const val TextSecondary = 0xB8EBEBF5.toInt()
    const val TextMuted = 0x73EBEBF5
}

/**
 * Ícone Lucide (o mesmo desenho das telas e do celular) pintado no Canvas, para caber nos botões do player.
 * Troca de cor sozinho quando a View dona dele ganha foco (o botão fica branco e o ícone escuro).
 * [label] escreve um texto no meio (o "10" dentro da seta de voltar/avançar 10 s).
 */
class LucideDrawable(
    paths: List<String>,
    private val sizePx: Int,
    private val normal: Int = W4c.Text,
    private val focused: Int = W4c.OnAction,
    filled: Boolean = false,
    private val strokeVp: Float = 2f,
    private val label: String? = null,
    labelTypeface: Typeface? = null,
) : Drawable() {
    private val parsed: List<Path> = paths.mapNotNull { runCatching { PathParser.createPathFromPathData(it) }.getOrNull() }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = if (filled) Paint.Style.FILL_AND_STROKE else Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = normal
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = labelTypeface; color = normal }
    private var isFocused = false

    override fun getIntrinsicWidth() = sizePx
    override fun getIntrinsicHeight() = sizePx
    override fun isStateful() = true

    override fun onStateChange(state: IntArray): Boolean {
        val f = state.contains(android.R.attr.state_focused)
        if (f == isFocused) return false
        isFocused = f
        paint.color = if (f) focused else normal
        textPaint.color = paint.color
        invalidateSelf()
        return true
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        // os caminhos do Lucide vêm numa caixa de 24×24: escala para o tamanho do ícone
        val s = b.width() / 24f
        canvas.save()
        canvas.translate(b.left.toFloat(), b.top.toFloat())
        canvas.scale(s, s)
        paint.strokeWidth = strokeVp
        parsed.forEach { canvas.drawPath(it, paint) }
        canvas.restore()
        label?.let {
            textPaint.textSize = b.width() * 0.3f
            val y = b.exactCenterY() - (textPaint.ascent() + textPaint.descent()) / 2 + b.height() * 0.03f
            canvas.drawText(it, b.exactCenterX(), y, textPaint)
        }
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha; textPaint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter; textPaint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** Barra de tempo do W4: trilho fino, parte assistida em ciano e uma bolinha branca no ponto atual. */
class TimeBar(context: Context) : View(context) {
    var max = 1000
    var progress = 0
        set(v) { if (field != v) { field = v; invalidate() } }
    /** Em foco (a linha da barra): mais grossa, para ver que dá para mexer. */
    var thick = false
        set(v) { if (field != v) { field = v; invalidate() } }
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33FFFFFF }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = W4c.Brand }
    private val knob = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = W4c.Text }

    override fun onDraw(canvas: Canvas) {
        val h = context.ui(if (thick) 6f else 4f)
        val r = context.ui(if (thick) 9f else 7f)
        val cy = height / 2f
        val left = r
        val right = width - r
        val x = left + (right - left) * (progress.toFloat() / max).coerceIn(0f, 1f)
        canvas.drawRoundRect(left, cy - h / 2, right, cy + h / 2, h, h, track)
        canvas.drawRoundRect(left, cy - h / 2, x, cy + h / 2, h, h, fill)
        canvas.drawCircle(x, cy, r, knob)
    }
}

/**
 * Controles do player no visual W4 (o mesmo do celular): título em cima; no meio, voltar 10 s / play / avançar 10 s
 * (no ao vivo, canal anterior / próximo); embaixo, a barra de tempo e as pílulas de vidro com ícone.
 * O controle remoto anda em três andares: meio → barra de tempo → pílulas (ver dispatchKeyEvent do PlayerActivity).
 */
class PlayerControls(private val context: Context, root: FrameLayout) {

    private fun dp(v: Int) = context.ui(v)
    private fun dpf(v: Float) = context.ui(v)

    // mesma fonte (Inter) do resto do app; se a fonte falhar, fica a do sistema
    private val interBold: Typeface = runCatching { androidx.core.content.res.ResourcesCompat.getFont(context, dev.guisousa.minhatv.R.font.inter_bold) }.getOrNull() ?: Typeface.DEFAULT_BOLD
    private val interRegular: Typeface = runCatching { androidx.core.content.res.ResourcesCompat.getFont(context, dev.guisousa.minhatv.R.font.inter_regular) }.getOrNull() ?: Typeface.DEFAULT
    private fun glass(radius: Float, fill: Int = W4c.Glass, stroke: Int = W4c.BorderStrong) =
        GradientDrawable().apply { setColor(fill); setStroke(dp(1), stroke); cornerRadius = radius }
    private fun solid(radius: Float, color: Int) = GradientDrawable().apply { setColor(color); cornerRadius = radius }

    val top: LinearLayout
    val center: LinearLayout
    val bottom: LinearLayout
    val kicker: TextView
    val title: TextView
    val epgLine: TextView
    val timeRow: LinearLayout
    val position: TextView
    val duration: TextView
    val progress: TimeBar
    /** "Ir para 1:02:30", em cima da barra de tempo enquanto ◀▶ escolhem o ponto. */
    val seekLabel: TextView
    /** Pílulas (Legendas, Áudio, Fonte...): rolam para o lado se não couberem. */
    private val pills: LinearLayout
    private val pillsScroll: HorizontalScrollView
    /** Canto direito de baixo: episódio anterior / próximo episódio. */
    private val extras: LinearLayout

    var visible = false
        private set

    init {
        top = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            // escurece só onde ficam os textos, sem brilho colorido (igual ao celular);
            // forte o bastante pro título ler bem até em cena clara
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xF0000000.toInt(), 0xA6000000.toInt(), 0x00000000))
            setPadding(dp(48), dp(32), dp(300), dp(110))
            visibility = View.GONE
        }
        kicker = label(13f, W4c.TextSecondary)
        title = label(26f, W4c.Text, bold = true)
        epgLine = label(14f, W4c.TextSecondary)
        top.addView(kicker)
        top.addView(title, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2) })
        top.addView(epgLine, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        root.addView(top, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))

        center = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        root.addView(center, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))

        bottom = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xF0000000.toInt(), 0xB3000000.toInt(), 0x00000000))
            setPadding(dp(48), dp(120), dp(48), dp(32))
            visibility = View.GONE
        }
        seekLabel = label(15f, W4c.OnAction, bold = true).apply {
            background = solid(dpf(999f), W4c.Action)
            setPadding(dp(12), dp(4), dp(12), dp(4))
            visibility = View.INVISIBLE
        }
        bottom.addView(seekLabel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) })
        // a barra de tempo recebe foco (filme/episódio): ◀▶ escolhem o ponto e OK pula
        timeRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), glass(dpf(999f), fill = 0x1FFFFFFF, stroke = W4c.BorderStrong))
                addState(intArrayOf(), GradientDrawable().apply { setColor(0x00000000) })
            }
        }
        position = label(13f, W4c.TextSecondary)
        duration = label(13f, W4c.TextSecondary)
        progress = TimeBar(context)
        timeRow.addView(position)
        timeRow.addView(progress, LinearLayout.LayoutParams(0, dp(22), 1f).apply { setMargins(dp(14), 0, dp(14), 0) })
        timeRow.addView(duration)
        // em foco: barra mais grossa e tempo em branco
        timeRow.setOnFocusChangeListener { _, has ->
            progress.thick = has
            position.setTextColor(if (has) W4c.Text else W4c.TextSecondary)
            duration.setTextColor(if (has) W4c.Text else W4c.TextSecondary)
        }
        bottom.addView(timeRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) })

        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        pills = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            // espaço para a pílula em foco crescer sem ser cortada
            setPadding(dp(4), dp(6), dp(4), dp(6))
        }
        pillsScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            addView(pills)
        }
        extras = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(pillsScroll, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(extras)
        bottom.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(bottom, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
    }

    private fun label(sp: Float, color: Int, bold: Boolean = false) = TextView(context).apply {
        setTextColor(color)
        textSizeUi(sp)
        typeface = if (bold) interBold else interRegular
        maxLines = 1
        includeFontPadding = false
        ellipsize = android.text.TextUtils.TruncateAt.END
    }

    /** Vidro escuro com borda fina; em foco, branco (a cor de ação do W4). */
    private fun glassBg(radius: Float, idle: Drawable = glass(radius)) = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_focused), solid(radius, W4c.Action))
        addState(intArrayOf(), idle)
    }

    /**
     * Botão branco cheio (play, "Próximo episódio"): ele já é branco, então o foco aparece como um anel em volta.
     * O botão parado guarda o mesmo espaço do anel, para não pular de tamanho.
     */
    private fun actionBg(radius: Float): StateListDrawable {
        val gap = dp(5)
        fun inner() = solid(radius, W4c.Action)
        val ring = GradientDrawable().apply { setColor(0x00000000); setStroke(dp(2), W4c.Action); cornerRadius = radius + gap }
        val focused = LayerDrawable(arrayOf(ring, inner())).apply { setLayerInset(1, gap, gap, gap, gap) }
        val idle = LayerDrawable(arrayOf(inner())).apply { setLayerInset(0, gap, gap, gap, gap) }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), focused)
            addState(intArrayOf(), idle)
        }
    }

    /** Cresce um pouco no foco, como os cartões das telas. */
    private fun View.focusGrow(extra: ((Boolean) -> Unit)? = null) {
        setOnFocusChangeListener { v, has ->
            v.animate().scaleX(if (has) 1.08f else 1f).scaleY(if (has) 1.08f else 1f).setDuration(140).start()
            extra?.invoke(has)
        }
    }

    private fun iconOnly(icon: LucideDrawable, size: Int, iconSize: Int, bg: Drawable, description: String, onClick: () -> Unit) = TextView(context).apply {
        background = bg
        isFocusable = true
        isClickable = true
        contentDescription = description
        icon.setBounds(0, 0, iconSize, iconSize)
        setCompoundDrawables(icon, null, null, null)
        val pad = (size - iconSize) / 2
        setPadding(pad, pad, pad, pad)
        setOnClickListener { onClick() }
        focusGrow()
    }

    /** Botão redondo de vidro só com ícone (canal anterior/próximo, episódio anterior). */
    fun roundButton(paths: List<String>, description: String, size: Int = 52, iconSize: Int = 22, onClick: () -> Unit): TextView =
        iconOnly(LucideDrawable(paths, dp(iconSize)), dp(size), dp(iconSize), glassBg(dpf(999f)), description, onClick)

    /** Voltar/avançar 10 s: a seta redonda com o "10" dentro, sem fundo (branco no foco). */
    fun skipButton(back: Boolean, description: String, onClick: () -> Unit): TextView {
        val icon = LucideDrawable(if (back) Lucide.RotateCcw else Lucide.RotateCw, dp(32), strokeVp = 1.8f, label = "10", labelTypeface = interBold)
        return iconOnly(icon, dp(58), dp(32), glassBg(dpf(999f), idle = GradientDrawable().apply { setColor(0x00000000) }), description, onClick)
    }

    /** O play/pause do meio: círculo branco cheio com o ícone escuro. */
    fun playButton(onClick: () -> Unit): TextView =
        iconOnly(playIcon(true), dp(64 + 10), dp(28), actionBg(dpf(999f)), "Pausar", onClick)

    fun playIcon(playing: Boolean) = LucideDrawable(if (playing) Lucide.Pause else Lucide.Play, dp(28), normal = W4c.OnAction, focused = W4c.OnAction, filled = true)

    /** Troca o ícone de um botão (play ↔ pause, + ↔ ✓) mantendo o tamanho. */
    fun setIcon(button: TextView, icon: LucideDrawable) {
        val size = icon.intrinsicWidth
        icon.setBounds(0, 0, size, size)
        icon.state = button.drawableState
        val d = button.compoundDrawables
        button.setCompoundDrawables(icon, d[1], d[2], d[3])
    }

    /** Pílula de vidro com ícone e texto (Legendas, Áudio, Fonte...), como as do celular. */
    fun pill(text: String, paths: List<String>, onClick: () -> Unit): TextView = TextView(context).apply {
        background = glassBg(dpf(999f))
        isFocusable = true
        isClickable = true
        this.text = text
        textSizeUi(14f)
        typeface = interBold
        maxLines = 1
        includeFontPadding = false
        gravity = Gravity.CENTER_VERTICAL
        compoundDrawablePadding = dp(8)
        val icon = LucideDrawable(paths, dp(17))
        icon.setBounds(0, 0, dp(17), dp(17))
        setCompoundDrawables(icon, null, null, null)
        setPadding(dp(16), dp(11), dp(18), dp(11))
        setOnClickListener { onClick() }
        // cor do texto trocada na mão: em algumas TVs a lista de cores por estado não era aplicada
        setTextColor(W4c.Text)
        focusGrow { has -> setTextColor(if (has) W4c.OnAction else W4c.Text) }
    }

    /** Botão principal branco com ícone e texto ("Próximo episódio"). */
    fun primaryPill(text: String, paths: List<String>, onClick: () -> Unit): TextView = TextView(context).apply {
        background = actionBg(dpf(999f))
        isFocusable = true
        isClickable = true
        this.text = text
        textSizeUi(14f)
        typeface = interBold
        maxLines = 1
        includeFontPadding = false
        gravity = Gravity.CENTER_VERTICAL
        compoundDrawablePadding = dp(8)
        val icon = LucideDrawable(paths, dp(17), normal = W4c.OnAction, focused = W4c.OnAction, filled = true)
        icon.setBounds(0, 0, dp(17), dp(17))
        setCompoundDrawables(icon, null, null, null)
        setPadding(dp(16 + 5), dp(11 + 5), dp(18 + 5), dp(11 + 5))
        setTextColor(W4c.OnAction)
        setOnClickListener { onClick() }
        focusGrow()
    }

    /** Botão só com texto (cartão de erro, "A seguir"): mesma pílula de vidro. */
    fun textButton(text: String, onClick: () -> Unit): TextView = TextView(context).apply {
        background = glassBg(dpf(999f))
        isFocusable = true
        isClickable = true
        this.text = text
        textSizeUi(15f)
        typeface = interBold
        maxLines = 1
        setPadding(dp(22), dp(12), dp(22), dp(12))
        setOnClickListener { onClick() }
        // cor do texto trocada na mão: em algumas TVs a lista de cores por estado não era aplicada
        // e o botão em foco ficava branco com texto branco
        setTextColor(W4c.Text)
        setOnFocusChangeListener { _, has -> setTextColor(if (has) W4c.OnAction else W4c.Text) }
    }

    fun setCenter(views: List<View>) {
        center.removeAllViews()
        views.forEachIndexed { i, v ->
            center.addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { if (i > 0) marginStart = dp(36) })
        }
    }

    fun setButtons(left: List<View>, right: List<View>) {
        pills.removeAllViews()
        extras.removeAllViews()
        left.forEachIndexed { i, v -> pills.addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { if (i > 0) marginStart = dp(10) }) }
        right.forEach { extras.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(10) }) }
        pillsScroll.scrollTo(0, 0)
    }

    private fun usable(group: ViewGroup) = (0 until group.childCount).map { group.getChildAt(it) }.filter { it.visibility == View.VISIBLE && it.isFocusable }
    fun centerViews(): List<View> = usable(center)
    fun bottomViews(): List<View> = usable(pills) + usable(extras)

    /** Em que andar está [v]: 0 = meio, 2 = pílulas, -1 = nenhum (a barra de tempo é o andar 1). */
    fun floorOf(v: View?): Int = when {
        v == null -> -1
        v.parent === center -> 0
        v.parent === pills || v.parent === extras -> 2
        else -> -1
    }

    /** ◀▶ dentro de um andar: anda para o vizinho e para nas pontas (não pula para outro andar). */
    fun moveInFloor(focused: View, dir: Int) {
        val list = if (floorOf(focused) == 0) centerViews() else bottomViews()
        val i = list.indexOf(focused)
        if (i < 0) return
        list.getOrNull(i + dir)?.requestFocus()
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

    /** Botão principal do meio (o play; no ao vivo, o 1º): volta a ter o foco quando o carregando termina. */
    var mainButton: View? = null

    /**
     * Carregando: o círculo fica no meio da tela, no lugar dos botões do meio — é a mesma tela
     * do player, não uma caixa à parte. Título e pílulas (ex.: Fonte) continuam usáveis.
     */
    var loading = false
        set(v) { if (field == v) return; field = v; syncCenter() }
    /** O foco saiu do meio por causa do carregando; quando terminar, volta pro [mainButton]. */
    private var focusParked = false

    private fun syncCenter() {
        val showIt = visible && !loading
        if (!showIt && center.findFocus() != null) {
            bottomViews().firstOrNull()?.requestFocus()
            focusParked = true
        }
        center.visibility = if (showIt) View.VISIBLE else View.GONE
        if (showIt && focusParked) {
            focusParked = false
            val f = center.rootView.findFocus()
            if (f == null || floorOf(f) == 2) (mainButton ?: centerViews().firstOrNull())?.requestFocus()
        }
    }

    fun show(focus: View?) {
        val was = visible
        visible = true
        top.visibility = View.VISIBLE
        bottom.visibility = View.VISIBLE
        syncCenter()
        if (!was) {
            if (loading && focus != null && floorOf(focus) == 0) {
                bottomViews().firstOrNull()?.requestFocus()
                focusParked = true
            } else focus?.requestFocus()
        }
    }

    fun hide() {
        top.visibility = View.GONE
        center.visibility = View.GONE
        bottom.visibility = View.GONE
        visible = false
        focusParked = false
    }

    // ---------- Painel de escolhas (legendas, áudio, fonte, canais...) ----------

    data class Choice(val label: String, val detail: String? = null, val selected: Boolean = false)

    private val panel = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        // painel lateral de vidro, como o do celular
        background = glass(dpf(20f), fill = W4c.GlassSolid, stroke = W4c.Border)
        setPadding(dp(16), dp(24), dp(16), dp(16))
        visibility = View.GONE
    }
    // título pequeno em maiúsculas, apagado (igual ao painel do celular)
    private val panelTitle = label(12f, W4c.TextMuted, bold = true).apply {
        letterSpacing = 0.1f
        setPadding(dp(14), 0, dp(14), dp(14))
    }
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

    /** Abre o painel do lado direito. O foco começa no item escolhido agora. [onClosed] só roda se fechar com VOLTAR. */
    fun showPanel(title: String, items: List<Choice>, onClosed: (() -> Unit)? = null, onPick: (Int) -> Unit) {
        panelTitle.text = title.uppercase()
        panelList.removeAllViews()
        var focusView: View? = null
        val r = dpf(12f)
        items.forEachIndexed { i, c ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_focused), solid(r, W4c.Action))
                    addState(intArrayOf(), solid(r, if (c.selected) 0x24FFFFFF else 0x00000000))
                }
                isFocusable = true
                isClickable = true
                minimumHeight = dp(48)
                setPadding(dp(14), dp(10), dp(14), dp(10))
                setOnClickListener { onPanelClosed = null; hidePanel(); onPick(i) }
            }
            val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            val main = label(16f, W4c.Text, bold = c.selected).apply { text = c.label }
            val sub = c.detail?.let { d -> label(13f, W4c.TextMuted).apply { text = d } }
            texts.addView(main)
            sub?.let { texts.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(3) }) }
            row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            // o escolhido agora leva o ✓ do lado direito; o ícone escurece junto com a linha em foco
            if (c.selected) {
                val check = ImageView(context).apply {
                    isDuplicateParentStateEnabled = true
                    setImageDrawable(LucideDrawable(Lucide.Check, dp(18)))
                }
                row.addView(check, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginStart = dp(10) })
            }
            // em foco: fundo branco, texto escuro
            row.setOnFocusChangeListener { _, has ->
                main.setTextColor(if (has) W4c.OnAction else W4c.Text)
                sub?.setTextColor(if (has) 0xFF52525B.toInt() else W4c.TextMuted)
            }
            panelList.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(2) })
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
