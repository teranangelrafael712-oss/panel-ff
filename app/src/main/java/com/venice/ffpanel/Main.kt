package com.venice.ffpanel

import android.app.Activity
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.hypot

class MainActivity : Activity() {
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        val d = resources.displayMetrics.density
        val p = (16 * d).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(p, p * 3, p, p)
        }
        root.addView(TextView(this).apply {
            textSize = 15f
            text = "FF Panel\n\n1. Permiso de superposición\n2. Servicio de accesibilidad\n3. Iniciar panel\n\nDespués abre Free Fire."
        })
        root.addView(Button(this).apply {
            text = "1 · Activar superposición"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            }
        })
        root.addView(Button(this).apply {
            text = "2 · Activar accesibilidad"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        })
        root.addView(Button(this).apply {
            text = "3 · Iniciar panel"
            setOnClickListener {
                val mpm = getSystemService(MediaProjectionManager::class.java)
                startActivityForResult(mpm.createScreenCaptureIntent(), 1)
            }
        })
        setContentView(root)
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (req == 1 && res == RESULT_OK && data != null) {
            ProjectionHolder.code = res
            ProjectionHolder.data = data
            startForegroundService(Intent(this, FloatingService::class.java))
            finish()
        }
    }
}

object ProjectionHolder {
    var code = 0
    var data: Intent? = null
}

class TouchService : AccessibilityService() {
    override fun onServiceConnected() { inst = this }
    override fun onDestroy() { if (inst === this) inst = null; super.onDestroy() }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, ms: Long) {
        val path = Path().apply { moveTo(x1, y1); lineTo(x2, y2) }
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, ms))
            .build()
        dispatchGesture(g, null, null)
    }

    companion object { var inst: TouchService? = null }
}

object AimEngine {
    data class Target(val x: Float, val y: Float, val hits: Int)

    fun find(buf: IntArray, w: Int, h: Int, fov: Float, cx: Float, cy: Float): Target? {
        val step = 4
        val fov2 = fov * fov
        val pts = ArrayList<IntArray>(256)
        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                val c = buf[y * w + x]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                if (r > 165 && g < 95 && b < 95 && r - g > 75) {
                    val dx = x - cx
                    val dy = y - cy
                    if (dx * dx + dy * dy <= fov2) pts.add(intArrayOf(x, y))
                }
                x += step
            }
            y += step
        }
        if (pts.size < 8) return null
        val used = BooleanArray(pts.size)
        var best: Target? = null
        var bestDist = Float.MAX_VALUE
        for (i in pts.indices) {
            if (used[i]) continue
            var sx = 0; var sy = 0; var n = 0
            for (j in i until pts.size) {
                if (used[j]) continue
                if (hypot((pts[j][0] - pts[i][0]).toFloat(), (pts[j][1] - pts[i][1]).toFloat()) < 40f) {
                    used[j] = true
                    sx += pts[j][0]; sy += pts[j][1]; n++
                }
            }
            if (n < 6) continue
            val mx = sx / n.toFloat()
            val my = sy / n.toFloat()
            val dist = hypot(mx - cx, my - cy)
            if (dist < bestDist) { bestDist = dist; best = Target(mx, my, n) }
        }
        return best
    }
}
