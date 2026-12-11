package io.github.lengsukq.opaldesk

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Display
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Requests arrive only through the already UID-verified BridgeProvider. */
internal object HostBlackoutSession {
    private val lock = Any()
    private val main = Handler(Looper.getMainLooper())
    private var current: Request? = null
    private var closing: Request? = null

    class Request(val token: String, val daemon: IBinder) {
        val ready = CountDownLatch(1)
        val stopped = CountDownLatch(1)
        var drawn = false
        var activity: HostBlackoutActivity? = null
        var death: IBinder.DeathRecipient? = null
    }

    fun handle(extras: Bundle?): Bundle {
        val token = extras?.getString("blackoutToken").orEmpty()
        val ok = if (token.isEmpty()) false else when (extras?.getString("operation")) {
            "prepare" -> !BridgeService.sUserStopping && prepare(token, extras.getBinder("daemonLifetime"))
            "await" -> await(token)
            "hide" -> cancel(token, true)
            else -> false
        }
        return Bundle().apply { putBoolean("ok", ok) }
    }

    private fun prepare(token: String, daemon: IBinder?): Boolean {
        if (daemon == null || !daemon.isBinderAlive) return false
        synchronized(lock) {
            val previous = current
            if (previous != null) return previous.token == token && previous.daemon == daemon
            if (closing != null) return false
            val request = Request(token, daemon)
            val death = IBinder.DeathRecipient { cancel(token, false) }
            request.death = death
            current = request
            try {
                daemon.linkToDeath(death, 0)
            } catch (_: Exception) {
                current = null
                return false
            }
            return true
        }
    }

    fun attach(token: String, activity: HostBlackoutActivity): Request? = synchronized(lock) {
        val request = current?.takeIf { it.token == token && it.daemon.isBinderAlive && it.activity == null }
            ?: return@synchronized null
        request.activity = activity
        request
    }

    fun drawn(request: Request) = synchronized(lock) {
        if (current === request) {
            request.drawn = true
            request.ready.countDown()
        }
    }

    private fun await(token: String): Boolean {
        val request = synchronized(lock) { current?.takeIf { it.token == token } } ?: return false
        if (!request.ready.await(1800, TimeUnit.MILLISECONDS)) return false
        return synchronized(lock) { current === request && request.drawn }
    }

    private fun cancel(token: String, wait: Boolean): Boolean {
        val request = synchronized(lock) {
            val item = current?.takeIf { it.token == token }
                ?: closing?.takeIf { it.token == token } ?: return true
            if (current === item) {
                current = null
                if (item.activity != null) closing = item
                unlink(item)
                item.ready.countDown()
            }
            item
        }
        val activity = request.activity ?: return true
        main.post { activity.finishAndRemoveTask() }
        return !wait || request.stopped.await(1800, TimeUnit.MILLISECONDS)
    }

    fun stopped(request: Request) {
        val userDismissed = synchronized(lock) {
            val active = current === request
            if (active) {
                current = null
                unlink(request)
            }
            if (closing === request) closing = null
            request.ready.countDown()
            request.stopped.countDown()
            active
        }
        if (userDismissed) BridgeClient.notifyHostBlackoutDismissedAsync(request.token)
    }

    private fun unlink(request: Request) {
        request.death?.let { runCatching { request.daemon.unlinkToDeath(it, 0) } }
    }
}

/** Primary display only; no overlay permission, hidden API or Shell ViewRoot is needed. */
class HostBlackoutActivity : Activity() {
    private var request: HostBlackoutSession.Request? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (display?.displayId != Display.DEFAULT_DISPLAY) {
            finishAndRemoveTask()
            return
        }
        val active = HostBlackoutSession.attach(intent.getStringExtra("blackoutToken").orEmpty(), this)
        if (active == null) {
            finishAndRemoveTask()
            return
        }
        request = active
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        window.setDecorFitsSystemWindows(false)
        window.setBackgroundDrawableResource(android.R.color.black)
        val black = View(this).apply {
            setBackgroundColor(Color.BLACK)
            val detector = GestureDetector(this@HostBlackoutActivity, object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: MotionEvent): Boolean = true
                override fun onDoubleTap(e: MotionEvent): Boolean {
                    io.github.lengsukq.opaldesk.diagnostics.OpalLogStore.i("ScreenPower", "pseudo_blackout double_tap_exit")
                    finishAndRemoveTask()
                    return true
                }
            })
            setOnTouchListener { _, event ->
                detector.onTouchEvent(event)
                true
            }
        }
        setContentView(black)
        hideBars()
        black.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                black.viewTreeObserver.removeOnPreDrawListener(this)
                black.post { HostBlackoutSession.drawn(active) }
                return true
            }
        })
    }

    private fun hideBars() {
        window.insetsController?.apply {
            systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsets.Type.systemBars())
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && request != null) hideBars()
    }

    override fun onStop() {
        super.onStop()
        request?.let(HostBlackoutSession::stopped)
        request = null
        if (!isFinishing) finishAndRemoveTask()
    }
}
