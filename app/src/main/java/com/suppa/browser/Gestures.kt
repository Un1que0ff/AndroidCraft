package com.suppa.browser

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.webkit.WebView
import android.widget.FrameLayout
import kotlin.math.abs
import kotlin.math.min

/**
 * A page's WebView. It tells [Gestures] about every touch (pull down to
 * reload, the address bar that follows your finger) before the page gets it;
 * the page always gets every touch too (Gestures never takes one away).
 */
@SuppressLint("ViewConstructor")
class PageView(ctx: Context) : WebView(ctx) {
    /**
     * The down time of the touch the page got when the bar handed the finger back (0: none).
     * The page's engine knows a touch by its down time: the new touch has its own, and the rest
     * of the finger's moves are passed on with it (a clean new touch, like a real one).
     */
    private var newDown = 0L

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) newDown = 0L
        val out = Gestures.onTouch(this, e)
        // A tap after the address bar or a menu had the focus: the page takes it
        // first, so its drop-down lists (<select>) and text fields open on the first tap.
        if (e.actionMasked == MotionEvent.ACTION_DOWN && !hasFocus()) requestFocus()
        when (out) {
            Gestures.Out.PASS -> {
                if (newDown == 0L) return pass(e)
                val c = withDownTime(e, newDown)
                if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) newDown = 0L
                return try { pass(c) } finally { c.recycle() }
            }
            Gestures.Out.SWALLOW -> return true
            else -> {}
        }
        // The bar takes the swipe: the page's touch is called off (no scroll, tap or long press).
        if (out == Gestures.Out.CANCEL || out == Gestures.Out.CANCEL_REDOWN) send(e, MotionEvent.ACTION_CANCEL, e.y, e.eventTime)
        // The bar is all the way: the page gets a new touch, right where the finger is now, and
        // scrolls from there by itself. (Nothing made up: a jump in a new touch, even a small one,
        // makes the page's scrolling run ahead and then fall back, the text jerks on fast swipes.)
        if (out == Gestures.Out.REDOWN || out == Gestures.Out.CANCEL_REDOWN)
            send(e, MotionEvent.ACTION_DOWN, e.y - Gestures.outMoved, e.eventTime)
        return true
    }

    /** A touch for the page at [y] in the page, with the finger's true place on screen (like a real one). */
    private fun send(e: MotionEvent, action: Int, y: Float, time: Long) {
        val pp = arrayOf(MotionEvent.PointerProperties().also { e.getPointerProperties(0, it) })
        // Made on screen, then moved into the page: the page knows where it is on screen from
        // the difference (a made-up touch without it looks as if the page were at the very top).
        val pc = arrayOf(MotionEvent.PointerCoords().also { e.getPointerCoords(0, it); it.x = e.rawX; it.y = e.rawY })
        // A new touch starts now; calling one off uses the down time the page knows it by.
        val down = when {
            action == MotionEvent.ACTION_DOWN -> time
            newDown != 0L -> newDown
            else -> e.downTime
        }
        newDown = if (action == MotionEvent.ACTION_DOWN) time else 0L
        val m = MotionEvent.obtain(down, time, action, 1, pp, pc, e.metaState, e.buttonState,
            e.xPrecision, e.yPrecision, e.deviceId, e.edgeFlags, e.source, e.flags)
        m.offsetLocation(e.x - e.rawX, y - e.rawY)
        try { pass(m) } finally { m.recycle() }
    }

    /** Gives the page a touch. */
    private fun pass(m: MotionEvent): Boolean = super.dispatchTouchEvent(m)

    /** A copy of [e] (every finger, every in-between sample, the same place on screen) with another down time. */
    private fun withDownTime(e: MotionEvent, down: Long): MotionEvent {
        val n = e.pointerCount
        val h = e.historySize
        // Built on screen, then moved into the page, so the copy knows where the page is on screen.
        val ox = e.rawX - e.getX(0)
        val oy = e.rawY - e.getY(0)
        val pp = Array(n) { i -> MotionEvent.PointerProperties().also { e.getPointerProperties(i, it) } }
        fun coords(pos: Int): Array<MotionEvent.PointerCoords> = Array(n) { i ->
            MotionEvent.PointerCoords().also {
                if (pos < h) e.getHistoricalPointerCoords(i, pos, it) else e.getPointerCoords(i, it)
                it.x += ox; it.y += oy
            }
        }
        val c = MotionEvent.obtain(down, if (h > 0) e.getHistoricalEventTime(0) else e.eventTime, e.action, n, pp, coords(0),
            e.metaState, e.buttonState, e.xPrecision, e.yPrecision, e.deviceId, e.edgeFlags, e.source, e.flags)
        for (pos in 1..h) c.addBatch(if (pos < h) e.getHistoricalEventTime(pos) else e.eventTime, coords(pos), e.metaState)
        c.offsetLocation(-ox, -oy)
        return c
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        Gestures.onScroll(this, t, t - oldt)
    }
}

/** Pull down to reload, and the address bar that hides while you scroll down (like Chrome). */
object Gestures {
    private var downX = 0f
    private var downY = 0f
    private var downAt = 0L
    private var atTop = false
    private var pulling = false
    private var pullFrom = 0f
    private var pull = 0f
    /** The page said this touch is its own (an inner list scrolled, a map, a game...). */
    private var vetoAt = 0L
    /** The page has no pull to reload (overscroll-behavior), but the bar still follows. */
    private var pullVetoAt = 0L
    private var touching = false
    private var lastTouch = 0L
    private var scrollSum = 0
    private var downRawX = 0f
    private var downRawY = 0f
    private var multi = false
    /** Scrolling after you let go (a fling), one way so far. */
    private var flingSum = 0
    /** This touch moves the bar (decided once it starts moving: up or down, one finger, the page's). */
    private var dragging = false
    private var decided = false
    /** When a touch the bar followed ended. */
    private var dragEndAt = 0L
    private var lastRawY = 0f
    lateinit var indicator: PullIndicator
    /** When the page last scrolled by itself or by your finger (not by AndroidCraft). */
    var lastScrollAt = 0L
    /** The page is still moving after you let go (a fling). */
    fun settling() = !touching && android.os.SystemClock.uptimeMillis() - lastScrollAt < 90

    private fun slop() = ViewConfiguration.get(MainActivity.act).scaledTouchSlop

    fun init(stage: FrameLayout) {
        indicator = PullIndicator(stage.context)
        stage.addView(indicator, FrameLayout.LayoutParams(U.dp(40f), U.dp(40f)).apply { gravity = android.view.Gravity.CENTER_HORIZONTAL })
        indicator.visibility = View.GONE
    }

    /** page.js: the page handles this touch itself (its own scrolling, preventDefault...). */
    fun veto(pullOnly: Boolean = false) {
        if (pullOnly) pullVetoAt = System.currentTimeMillis() else vetoAt = System.currentTimeMillis()
        if (pulling) cancelPull()
    }

    /** What the page gets of a touch while the bar follows the finger. */
    enum class Out { PASS, SWALLOW, CANCEL, REDOWN, CANCEL_REDOWN }
    /** For REDOWN: how far the page moved with the bar in this event. */
    var outMoved = 0f
        private set
    private var vt: android.view.VelocityTracker? = null
    /** The bar has the swipe: the page's touch was called off and it gets nothing until the bar is all the way. */
    private var held = false

    /** Moves the bar with the finger and says what the page gets of this touch. */
    fun onTouch(v: WebView, e: MotionEvent): Out {
        if (Tabs.activeView() !== v) return Out.PASS
        var out = Out.PASS
        // The finger's speed on screen (for a quick swipe the bar takes all of: the page still flings).
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { vt?.recycle(); vt = android.view.VelocityTracker.obtain() }
        vt?.let { t -> val c = MotionEvent.obtain(e); c.setLocation(e.rawX, e.rawY); t.addMovement(c); c.recycle() }
        lastTouch = System.currentTimeMillis()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touching = true
                downX = e.x
                downY = e.y
                downRawX = e.rawX
                downRawY = e.rawY
                multi = false
                flingSum = 0
                downAt = System.currentTimeMillis()
                atTop = !v.canScrollVertically(-1)
                pulling = false
                pull = 0f
                scrollSum = 0
                dragging = false
                decided = false
                held = false
                lastRawY = e.rawY
                MainActivity.act.holdBar()
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                multi = true; dragging = false; decided = true; if (pulling) cancelPull() else atTop = false
                if (held) out = Out.SWALLOW
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = e.y - downY
                val dx = e.x - downX
                val act = MainActivity.act
                if (!decided && !pulling) {
                    val ry = e.rawY - downRawY
                    val rx = e.rawX - downRawX
                    // Past the slop (the same as the page's): from here it is a swipe, not a tap.
                    if (abs(ry) > slop() || abs(rx) > slop()) {
                        decided = true
                        // Up or down, not a long press (selecting text), not a touch the page keeps.
                        dragging = act.barFollows() && e.pointerCount == 1 && abs(ry) > abs(rx) && vetoAt < downAt &&
                            System.currentTimeMillis() - downAt < ViewConfiguration.getLongPressTimeout()
                        // The whole move so far: the page hasn't scrolled yet, the bar takes it all.
                        lastRawY = downRawY
                    }
                }
                if (dragging) {
                    if (vetoAt >= downAt) {
                        // The page said it is its own after all: the bar stops, the page gets the finger back.
                        dragging = false
                        if (held) { held = false; outMoved = 0f; out = Out.REDOWN }
                    } else {
                        val d = e.rawY - lastRawY
                        lastRawY = e.rawY
                        val m = act.dragBar(d)
                        var cancel = false
                        if (m != 0f && !held) { held = true; cancel = true }
                        if (held && d != 0f && (m == 0f || act.barAtEnd(d < 0))) {
                            held = false
                            outMoved = m
                            out = if (cancel) Out.CANCEL_REDOWN else Out.REDOWN
                        } else if (cancel) out = Out.CANCEL
                        else if (held) out = Out.SWALLOW
                    }
                } else if (held) out = Out.SWALLOW
                if (!pulling) {
                    if (atTop && Prefs.pullRefresh && act.barShown() && !act.barPartway() && e.pointerCount == 1 && vetoAt < downAt && pullVetoAt < downAt && dy > slop() && dy > 2 * abs(dx) &&
                        System.currentTimeMillis() - downAt < 600 && !v.canScrollVertically(-1) && !MainActivity.act.isFullscreen()
                    ) {
                        pulling = true
                        pullFrom = e.y
                    }
                } else {
                    if (v.canScrollVertically(-1)) { cancelPull(); return out }
                    pull = e.y - pullFrom
                    if (pull < 0) { cancelPull(); atTop = false; return out }
                    indicator.drag(pull)
                }
            }
            MotionEvent.ACTION_UP -> {
                touching = false
                var flingY = 0f
                if (held) {
                    held = false
                    out = Out.SWALLOW
                    // A quick swipe the bar took all of: the bar goes the way it was thrown, the page flings.
                    vt?.let { t ->
                        val cfg = ViewConfiguration.get(v.context)
                        t.computeCurrentVelocity(1000, cfg.scaledMaximumFlingVelocity.toFloat())
                        if (abs(t.yVelocity) > cfg.scaledMinimumFlingVelocity * 4) flingY = t.yVelocity
                    }
                }
                if (dragging || MainActivity.act.barPartway()) dragEndAt = System.currentTimeMillis()
                if (flingY != 0f) {
                    MainActivity.act.settleBar(hide = flingY < 0)
                    v.flingScroll(0, (-flingY).toInt())
                } else if (MainActivity.act.barPartway()) MainActivity.act.settleBar()
                else if (!pulling && !dragging) barAfterSwipe(v, e)
                dragging = false
                if (pulling) {
                    pulling = false
                    if (pull > U.dp(PullIndicator.TRIGGER_DP).toFloat()) {
                        indicator.spin()
                        Commands.run("reload")
                    } else {
                        indicator.retract()
                    }
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                touching = false
                if (held) { held = false; out = Out.SWALLOW }
                dragging = false
                MainActivity.act.settleBar()
                if (pulling) cancelPull()
            }
        }
        return out
    }

    private fun cancelPull() {
        pulling = false
        indicator.retract()
    }

    /** You let go after a swipe the bar didn't follow (the page kept it): up hides the bar, down brings it back. */
    private fun barAfterSwipe(v: WebView, e: MotionEvent) {
        val act = MainActivity.act
        if (multi) return
        val fy = e.rawY - downRawY
        val fx = e.rawX - downRawX
        if (abs(fy) < U.dp(24f) || abs(fy) < 1.5f * abs(fx)) return
        val canScroll = v.canScrollVertically(1) || v.canScrollVertically(-1)
        // A long swipe that moved nothing: what the page is made of goes to the log (once per
        // page), to find out why a site can't be scrolled.
        if (abs(fy) > U.dp(80f) && scrollSum == 0) scrollReport(v, e.x, e.y)
        if (fy < 0) {
            // The page scrolled down, or it can't scroll at all (the bar is the only thing to move).
            // The page scrolled down, it is at its end, or it can't scroll at all.
            if (scrollSum > 0 || (!v.canScrollVertically(1) && vetoAt < downAt) || (!canScroll && vetoAt < downAt)) { U.log("bar: hide (swipe fy=$fy scrolled=$scrollSum)"); act.hideBar() }
        } else {
            // At the top a swipe down always brings it back, even on pages that keep their touches
            // (overscroll-behavior, own handlers): nothing else could, the page can't scroll up.
            if (scrollSum < 0 || !v.canScrollVertically(-1)) { U.log("bar: show (swipe down fy=$fy scrolled=$scrollSum top=${!v.canScrollVertically(-1)})"); act.showBar(true) }
        }
    }

    /** The page scrolled: the bar waits while your finger is down; a fling far enough one way moves it. */
    fun onScroll(v: WebView, y: Int, dy: Int) {
        if (Tabs.activeView() !== v || dy == 0) return
        lastScrollAt = android.os.SystemClock.uptimeMillis()
        val act = MainActivity.act
        if (touching) { scrollSum += dy; return }
        // At the top of the page (scrolled up to it, not just after the bar followed your finger:
        // the page can rest at its top with the bar hidden): the bar comes back.
        if (y <= 0 && dy < 0 && System.currentTimeMillis() - dragEndAt > 1000) { if (!act.barShown()) U.log("bar: show (top y=$y dy=$dy)"); act.showBar(true, force = true); return }
        // Only your fling, not the page moving by itself.
        if (System.currentTimeMillis() - lastTouch > 2500) return
        if ((dy > 0) != (flingSum > 0)) flingSum = 0
        flingSum += dy
        val need = U.dp(48f)
        if (flingSum > need && act.barShown()) act.hideBar()
        // (A fling never brings the bar back: only a swipe down does, or the top of the page.)
    }

    fun isTouching() = touching

    private var reportedUrl = ""

    private fun scrollReport(v: WebView, x: Float, y: Float) {
        val url = v.url ?: return
        if (url == reportedUrl || !url.startsWith("http")) return
        reportedUrl = url
        @Suppress("DEPRECATION") val f = v.scale.takeIf { it > 0f } ?: U.density()
        val js = """(function(x,y){try{var o=[],d=document,se=d.scrollingElement||d.documentElement,cs=function(e){return getComputedStyle(e)};
o.push('vp '+innerWidth+'x'+innerHeight+' vv '+(window.visualViewport?Math.round(visualViewport.height):'-')+' doc '+se.scrollHeight+' top '+se.scrollTop+' frames '+d.querySelectorAll('iframe,frame').length);
var m=d.querySelector('meta[name=viewport]');o.push('meta '+(m?m.content:'-'));
['documentElement','body'].forEach(function(k){var e=d[k];if(e){var c=cs(e);o.push(k+' h '+e.clientHeight+'/'+e.scrollHeight+' ov '+c.overflowY+' pos '+c.position+' ta '+c.touchAction+' ob '+c.overscrollBehaviorY);}});
var el=d.elementFromPoint(x,y),n=0;while(el&&n<14){var c=cs(el);if(el.scrollHeight>el.clientHeight+2||c.overflowY!=='visible'||c.position==='fixed'||c.touchAction!=='auto'){o.push((el.tagName+'.'+String(el.className||'').slice(0,30))+' h '+el.clientHeight+'/'+el.scrollHeight+' st '+el.scrollTop+' ov '+c.overflowY+' pos '+c.position+' ta '+c.touchAction+' pe '+c.pointerEvents);}el=el.parentElement;n++;}
return o.join(' | ');}catch(e){return 'err '+e;}})(${(x / f).toInt()},${(y / f).toInt()})"""
        v.evaluateJavascript(js) { r -> U.log("scroll check ${U.siteOf(url)}: ${r?.trim('"')?.take(1500)}") }
    }

    /** The tabs screen opens: the reload circle (drawn above the screens) goes at once. */
    fun hideIndicator() {
        if (!::indicator.isInitialized) return
        pulling = false
        indicator.stop()
    }

    /** A page finished loading: a spinning indicator goes away. */
    fun loaded() {
        if (indicator.visibility == View.VISIBLE && !pulling) indicator.retract()
    }
}

/** The round reload arrow that follows your finger (Chrome's pull-to-refresh circle). */
class PullIndicator(ctx: Context) : View(ctx) {
    companion object {
        const val TRIGGER_DP = 90f
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val box = RectF()
    private var progress = 0f
    private var spinning = false
    private var spinAngle = 0f
    private var anim: ValueAnimator? = null

    init {
        elevation = U.dp(6f).toFloat()
    }

    /** Where the page starts (its top inside the stage). */
    private fun top(): Float = MainActivity.act.pageTop()

    /** Its size (known before it was ever shown: on the first pull it is not laid out yet). */
    private fun size(): Int = layoutParams?.height?.takeIf { it > 0 } ?: height

    /** Which spin is running (an older spin's time limit leaves a newer one alone). */
    private var spinGen = 0

    fun drag(d: Float) {
        anim?.cancel()
        spinning = false
        visibility = VISIBLE
        val trigger = U.dp(TRIGGER_DP).toFloat()
        progress = min(1f, d / trigger)
        // Follows the finger, slower the further it goes.
        val travel = min(d * 0.55f, trigger * 0.9f)
        translationY = top() - size() + travel
        alpha = 0.4f + 0.6f * progress
        rotation = d * 0.8f
        invalidate()
    }

    fun spin() {
        anim?.cancel()
        spinning = true
        progress = 1f
        alpha = 1f
        translationY = top() + U.dp(16f)
        anim = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 800
            repeatCount = ValueAnimator.INFINITE
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener { spinAngle = it.animatedValue as Float; invalidate() }
            start()
        }
        // Never spins forever (a page that never finishes loading).
        val gen = ++spinGen
        U.later(8000) { if (spinning && gen == spinGen) retract() }
    }

    fun stop() {
        anim?.cancel()
        animate().cancel()
        spinning = false
        visibility = GONE
    }

    fun retract() {
        anim?.cancel()
        spinning = false
        if (visibility != VISIBLE) return
        animate().translationY(top() - size()).alpha(0f).setDuration(180).withEndAction { visibility = GONE }.start()
    }

    override fun onDraw(c: Canvas) {
        val accent = try { Color.parseColor(Prefs.accentColor()) } catch (_: Exception) { Color.MAGENTA }
        paint.color = try { Color.parseColor(Prefs.color("panel")) } catch (_: Exception) { Color.DKGRAY }
        val r = width / 2f
        c.drawCircle(r, r, r, paint)
        ring.color = accent
        ring.strokeWidth = U.dp(2.5f).toFloat()
        val p = U.dp(11f).toFloat()
        box.set(p, p, width - p, height - p)
        if (spinning) {
            c.drawArc(box, spinAngle, 270f, false, ring)
        } else {
            c.drawArc(box, -90f, 300f * progress, false, ring)
            if (progress >= 1f) {
                // Ready: a filled dot in the middle says "let go".
                paint.color = accent
                c.drawCircle(r, r, U.dp(3f).toFloat(), paint)
            }
        }
    }
}
