package com.hermes.agent.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.hermes.agent.data.appagent.AppInteractionSession
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * "Jeeves is driving ‹app› · Stop": a small pill at the top of the screen for as long as an app-control
 * session is live, drawn by the accessibility service as an accessibility overlay (no extra permission).
 * Stop ends the session at once; Jeeves must launch the app again, which asks the user again.
 *
 * The pill only covers itself (not focusable, wrap-content), so the user can keep using the phone and
 * the screen reader of the driven app is not disturbed; it is not part of the app window Jeeves reads.
 */
class DrivingOverlay(private val service: AccessibilityService) {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun appInteractionSession(): AppInteractionSession
    }

    private val session: AppInteractionSession =
        EntryPointAccessors.fromApplication(service.applicationContext, Deps::class.java).appInteractionSession()
    private val windowManager = service.getSystemService(WindowManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var view: View? = null
    private var expiryCheck: Job? = null

    fun start() {
        scope.launch {
            session.driving.collect { pkg -> if (pkg == null) hide() else show(pkg) }
        }
    }

    fun stop() {
        hide()
        scope.cancel()
    }

    private fun show(pkg: String) {
        hide()
        val label = runCatching {
            val pm = service.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        }.getOrDefault(pkg)
        val dp = service.resources.displayMetrics.density
        val pill = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((16 * dp).toInt(), (6 * dp).toInt(), (6 * dp).toInt(), (6 * dp).toInt())
            // Fixed dark pill with white text: readable over any app, in any theme (L-011).
            background = GradientDrawable().apply {
                cornerRadius = 24 * dp
                setColor(Color.argb(235, 20, 20, 20))
            }
            addView(TextView(service).apply {
                text = "Jeeves is driving $label"
                setTextColor(Color.WHITE)
                textSize = 14f
            })
            addView(Button(service).apply {
                text = "Stop"
                isAllCaps = false
                contentDescription = "Stop Jeeves controlling $label"
                setOnClickListener {
                    session.clear()
                    Toast.makeText(service, "Stopped. Jeeves no longer controls $label.", Toast.LENGTH_SHORT).show()
                }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginStart = (10 * dp).toInt()
            })
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (40 * dp).toInt()
        }
        runCatching { windowManager.addView(pill, params) }
            .onSuccess { view = pill }
            .onFailure { Timber.w(it, "Could not show the driving overlay") }
        // The session expires silently after its TTL; notice that and take the pill down.
        expiryCheck = scope.launch {
            while (true) {
                delay(EXPIRY_POLL_MS)
                if (!session.isActive()) break
            }
        }
    }

    private fun hide() {
        expiryCheck?.cancel()
        expiryCheck = null
        view?.let { runCatching { windowManager.removeView(it) } }
        view = null
    }

    private companion object {
        const val EXPIRY_POLL_MS = 15_000L
    }
}
