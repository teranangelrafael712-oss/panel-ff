package com.venice.ffpanel

import android.app.*
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import android.view.*
import android.widget.*
import kotlin.math.hypot
import kotlin.random.Random

class FloatingService : Service() {

    private lateinit var wm: WindowManager
    private lateinit var prefs: SharedPreferences
    private lateinit var main: Handler
    private var worker: HandlerThread? = null
    private var panel: View? = null
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var capW = 0
    private var capH = 0
    private val scale = 3
    private var lastShot = 0L
    private var active = true
    private var part = "chest"
    private var fov = 150f
    private var sens = 1.0f
    private var humanize = 90
    private var vOffset = 0f

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WindowManager::class.java)
        main = Handler(Looper.getMainLooper())
        prefs = getSharedPreferences("ffpanel", MODE_PRIVATE)
        active = prefs.getBoolean("active", true)
        part = prefs.getString("part", "chest") ?: "chest"
        fov = prefs.getFloat("fov", 150f)
        sens = prefs.getFloat("sens", 1.0f)
        humanize = prefs.getInt("humanize", 90)
        vOffset = prefs.getFloat("off", 0f)
        startForegroundCompat()
        buildPanel()
        startCapture()
    }

    private fun startForegroundCompat() {
        val ch = NotificationChannel("ff", "FF Panel", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        val n = Notification.Builder(this, "ff")
            .setContentTitle("FF Panel activo")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .build()
        if (Build.VERSION.SDK_INT >= 29)
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else startForeground(1, n)
    }

    private fun startCapture() {
        val data = ProjectionHolder.data ?: return
        val mpm = getSystemService(MediaProjectionManager::class.java)
        val mp = mpm.getMediaProjection(ProjectionHolder.code, data) ?: return
        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopSelf() }
        }, main)
        projection = mp
        val m = resources.displayMetrics
        capW = m.widthPixels / scale
        capH = m.heightPixels / scale
        reader = ImageReader.newInstance(capW, capH, PixelFormat.RGBA_8888, 2)
        display = mp.createVirtualDisplay(
            "ffcap", capW, capH, m.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader!!.surface, null, null
        )
        worker = HandlerThread("cap").also { it.start() }
        reader!!.setOnImageAvailableListener({ onFrame(it) }, Handler(worker!!.looper))
    }

    private fun onFrame(r: ImageReader) {
        val img = r.acquireLatestImage() ?: return
        try {
            if (!active) return
            if (TouchService.inst == null) return
            val now = SystemClock.uptimeMillis()
            if (now - lastShot < 55) return
            lastShot = now
            val plane = img.planes[0]
            val buf = IntArray(capW * capH)
            val bytes = plane.buffer
            var i = 0
            for (y in 0 until capH) {
                val off = y * plane.rowStride
                for (x in 0 until capW) {
                    val p = off + x * plane.pixelStride
                    val r0 = bytes.get(p).toInt() and 0xFF
                    val g0 = bytes.get(p + 1).toInt() and 0xFF
                    val b0 = bytes.get(p + 2).toInt() and 0xFF
                    buf[i++] = (0xFF shl 24) or (r0 shl 16) or (g0 shl 8) or b0
                }
            }
            val cx = capW / 2f
            val cy = capH / 2f
            val t = AimEngine.find(buf, capW, capH, fov / scale, cx, cy) ?: return
            val partOff = when (part) { "head" -> 13f; "neck" -> 22f; else -> 36f }
            val tx = (t.x + Random.nextInt(-2, 3)) * scale
            val ty = (t.y + partOff + vOffset + Random.nextInt(-2, 3)) * scale
            val realCx = capW * scale / 2f
            val realCy = capH * scale / 2f
            val dx = (tx - realCx) * sens
            val dy = (ty - realCy) * sens
            if (dx * dx + dy * dy < 49f) return
            val dur = (40 + hypot(dx, dy) / 12f).toInt().coerceIn(35, 95).toLong()
            val delay = if (humanize > 0) Random.nextLong(0, humanize.toLong()) else 0L
            main.postDelayed({
                TouchService.inst?.swipe(realCx, realCy, realCx + dx, realCy + dy, dur)
            }, delay)
        } finally {
            img.close()
        }
    }

    private fun save() {
        prefs.edit()
            .putBoolean("active", active)
            .putString("part", part)
            .putFloat("fov", fov)
            .putFloat("sens", sens)
            .putInt("humanize", humanize)
            .putFloat("off", vOffset)
            .apply()
    }

    private fun buildPanel() {
        val d = resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(Color.parseColor("#E6101418"))
                setStroke(dp(1), Color.parseColor("#2A6CF0"))
            }
        }
        val header = TextView(this).apply {
            text = "FF PANEL  ·  arrastra"
            setTextColor(Color.parseColor("#7FB2FF"))
            textSize = 11f
            setPadding(0, 0, 0, dp(8))
        }
        box.addView(header)
        box.addView(Switch(this).apply {
            text = "Aim assist"
            isChecked = active
            setTextColor(Color.WHITE)
            textSize = 13f
            setOnCheckedChangeListener { _, v -> active = v; save() }
        })
        box.addView(label("Punto de mira"))
        val group = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        listOf("head" to "Cabeza", "neck" to "Cuello", "chest" to "Pecho").forEach { (k, txt) ->
            group.addView(RadioButton(this).apply {
                id = View.generateViewId()
                tag = k
                text = txt
                textSize = 12f
                setTextColor(Color.WHITE)
                isChecked = part == k
            })
        }
        group.setOnCheckedChangeListener { g ->
            val b = g.findViewById<RadioButton>(g.checkedRadioButtonId) ?: return@setOnCheckedChangeListener
            part = b.tag as String
            save()
        }
        box.addView(group)
        val fovLabel = label("Campo de visión: ${fov.toInt()}")
        box.addView(fovLabel)
        box.addView(SeekBar(this).apply {
            max = 400; progress = fov.toInt()
            setOnSeekBarChangeListener(simple { p ->
                fov = p.coerceAtLeast(40).toFloat()
                fovLabel.text = "Campo de visión: $p"
                save()
            })
        })
        val sensLabel = label("Suavizado: ${(sens * 100).toInt()}%")
        box.addView(sensLabel)
        box.addView(SeekBar(this).apply {
            max = 100; progress = (sens * 100).toInt()
            setOnSeekBarChangeListener(simple { p ->
                sens = (p / 100f).coerceIn(0.3f, 1f)
                sensLabel.text = "Suavizado: $p%"
                save()
            })
        })
        val hLabel = label("Retardo humano: $humanize ms")
        box.addView(hLabel)
        box.addView(SeekBar(this).apply {
            max = 250; progress = humanize
            setOnSeekBarChangeListener(simple { p ->
                humanize = p
                hLabel.text = "Retardo humano: $p ms"
                save()
            })
        })
        val oLabel = label("Ajuste vertical: ${vOffset.toInt()}")
        box.addView(oLabel)
        box.addView(SeekBar(this).apply {
            max = 120; progress = 60 + vOffset.toInt()
            setOnSeekBarChangeListener(simple { p ->
                vOffset = (p - 60).toFloat()
                oLabel.text = "Ajuste vertical: ${p - 60}"
                save()
            })
        })
        box.addView(TextView(this).apply {
            text = "Cerrar"
            setTextColor(Color.parseColor("#FF7B7B"))
            textSize = 12f
            setPadding(0, dp(10), 0, 0)
            setOnClickListener { stopSelf() }
        })
        val lp = WindowManager.LayoutParams(
            dp(210), WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = dp(16); y = dp(120) }
        var d0x = 0f; var d0y = 0f; var x0 = 0; var y0 = 0
        header.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { d0x = e.rawX; d0y = e.rawY; x0 = lp.x; y0 = lp.y; true }
                MotionEvent.ACTION_MOVE -> {
                    lp.x = x0 + (e.rawX - d0x).toInt()
                    lp.y = y0 + (e.rawY - d0y).toInt()
                    wm.updateViewLayout(box, lp); true
                }
                else -> true
            }
        }
        wm.addView(box, lp)
        panel = box
    }

    private fun label(t: String) = TextView(this).apply {
        text = t
        textSize = 11f
        setTextColor(Color.parseColor("#9AA6B2"))
        setPadding(0, (8 * resources.displayMetrics.density).toInt(), 0, 0)
    }

    private fun simple(cb: (Int) -> Unit) = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) = cb(p)
        override fun onStartTrackingTouch(s: SeekBar?) {}
        override fun onStopTrackingTouch(s: SeekBar?) {}
    }

    override fun onDestroy() {
        super.onDestroy()
        panel?.let { runCatching { wm.removeView(it) } }
        reader?.close()
        display?.release()
        projection?.stop()
        worker?.quitSafely()
    }

    override fun onBind(i: android.content.Intent?) = null
}
