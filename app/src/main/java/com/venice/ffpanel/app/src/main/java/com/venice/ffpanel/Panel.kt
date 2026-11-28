
package com.venice.ffpanel

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView

class FloatingService : Service() {

    private lateinit var wm: WindowManager
    private lateinit var prefs: SharedPreferences
    private var panel: View? = null

    private var active = true
    private var part = "chest"
    private var fov = 150f
    private var sens = 1.0f
    private var humanize = 90
    private var vOffset = 0f

    override fun onCreate() {
        super.onCreate()

        wm = getSystemService(WindowManager::class.java)
        prefs = getSharedPreferences("ffpanel", MODE_PRIVATE)

        active = prefs.getBoolean("active", true)
        part = prefs.getString("part", "chest") ?: "chest"
        fov = prefs.getFloat("fov", 150f)
        sens = prefs.getFloat("sens", 1.0f)
        humanize = prefs.getInt("humanize", 90)
        vOffset = prefs.getFloat("off", 0f)

        startForegroundCompat()
        buildPanel()
    }

    private fun startForegroundCompat() {
        val channel = NotificationChannel(
            "ff",
            "FF Panel",
            NotificationManager.IMPORTANCE_LOW
        )

        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(channel)

        val notification = Notification.Builder(this, "ff")
            .setContentTitle("FF Panel activo")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .build()

        startForeground(1, notification)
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

        box.addView(TextView(this).apply {
            text = "Modo interfaz: sin automatización"
            setTextColor(Color.parseColor("#9AA6B2"))
            textSize = 10f
        })

        box.addView(Switch(this).apply {
            text = "Panel activo"
            isChecked = active
            setTextColor(Color.WHITE)
            textSize = 13f

            setOnCheckedChangeListener { _, checked ->
                active = checked
                save()
            }
        })

        box.addView(label("Punto de mira"))

        val group = RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
        }

        listOf(
            "head" to "Cabeza",
            "neck" to "Cuello",
            "chest" to "Pecho"
        ).forEach { (key, title) ->

            group.addView(RadioButton(this).apply {
                id = View.generateViewId()
                tag = key
                text = title
                textSize = 12f
                setTextColor(Color.WHITE)
                isChecked = part == key
            })
        }

        group.setOnCheckedChangeListener { g, checkedId ->
            val button = g.findViewById<RadioButton>(checkedId)
                ?: return@setOnCheckedChangeListener

            part = button.tag as String
            save()
        }

        box.addView(group)

        val fovLabel = label("Campo de visión: ${fov.toInt()}")
        box.addView(fovLabel)

        box.addView(SeekBar(this).apply {
            max = 400
            progress = fov.toInt()

            setOnSeekBarChangeListener(simple { p ->
                fov = p.coerceAtLeast(40).toFloat()
                fovLabel.text = "Campo de visión: $p"
                save()
            })
        })

        val sensLabel = label("Suavizado: ${(sens * 100).toInt()}%")
        box.addView(sensLabel)

        box.addView(SeekBar(this).apply {
            max = 100
            progress = (sens * 100).toInt()

            setOnSeekBarChangeListener(simple { p ->
                sens = (p / 100f).coerceIn(0.3f, 1f)
                sensLabel.text = "Suavizado: $p%"
                save()
            })
        })

        val hLabel = label("Retardo humano: $humanize ms")
        box.addView(hLabel)

        box.addView(SeekBar(this).apply {
            max = 250
            progress = humanize

            setOnSeekBarChangeListener(simple { p ->
                humanize = p
                hLabel.text = "Retardo humano: $p ms"
                save()
            })
        })

        val oLabel = label("Ajuste vertical: ${vOffset.toInt()}")
        box.addView(oLabel)

        box.addView(SeekBar(this).apply {
            max = 120
            progress = (60 + vOffset.toInt()).coerceIn(0, 120)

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

            setOnClickListener {
                stopSelf()
            }
        })

        val lp = WindowManager.LayoutParams(
            dp(230),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(16)
            y = dp(120)
        }

        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0

        header.setOnTouchListener { _, event ->
            when (event.action) {

                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = lp.x
                    startY = lp.y
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    lp.x = startX + (event.rawX - downX).toInt()
                    lp.y = startY + (event.rawY - downY).toInt()

                    wm.updateViewLayout(box, lp)
                    true
                }

                else -> true
            }
        }

        wm.addView(box, lp)
        panel = box
    }

    private fun label(text: String) =
        TextView(this).apply {
            this.text = text
            textSize = 11f
            setTextColor(Color.parseColor("#9AA6B2"))
            setPadding(
                0,
                (8 * resources.displayMetrics.density).toInt(),
                0,
                0
            )
        }

    private fun simple(callback: (Int) -> Unit) =
        object : SeekBar.OnSeekBarChangeListener {

            override fun onProgressChanged(
                seekBar: SeekBar?,
                progress: Int,
                fromUser: Boolean
            ) {
                callback(progress)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}

            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        }

    override fun onDestroy() {
        super.onDestroy()

        panel?.let {
            runCatching {
                wm.removeView(it)
            }
        }

        panel = null
    }

    override fun onBind(intent: android.content.Intent?): IBinder? {
        return null
    }
}
