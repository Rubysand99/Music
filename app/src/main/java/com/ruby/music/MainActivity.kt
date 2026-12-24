package com.ruby.music

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.SeekBar
import android.widget.TextView
import kotlin.concurrent.thread

class MainActivity : Activity() {

    private var service: PlayerService? = null
    private var all: List<Song> = emptyList()
    private val shown = mutableListOf<Song>()
    private var dragging = false
    private var visible = false

    private lateinit var search: EditText
    private lateinit var message: TextView
    private lateinit var adapter: ArrayAdapter<Song>
    private lateinit var title: TextView
    private lateinit var elapsed: TextView
    private lateinit var total: TextView
    private lateinit var seek: SeekBar
    private lateinit var playButton: Button
    private lateinit var shuffleButton: Button
    private lateinit var repeatButton: Button

    private val audioPermission =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE

    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            progress()
            handler.postDelayed(this, 500)
        }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            service = (binder as PlayerService.LocalBinder).service.also { it.onChange = ::render }
            service?.restore(all)
            render()
        }

        override fun onServiceDisconnected(name: ComponentName) {
            service = null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        bindService(Intent(this, PlayerService::class.java), connection, Context.BIND_AUTO_CREATE)
        if (!allowed()) {
            val wanted = mutableListOf(audioPermission)
            if (Build.VERSION.SDK_INT >= 33) wanted += Manifest.permission.POST_NOTIFICATIONS
            requestPermissions(wanted.toTypedArray(), 1)
        }
    }

    override fun onResume() {
        super.onResume()
        visible = true
        reload()
        render()
    }

    override fun onPause() {
        visible = false
        handler.removeCallbacks(tick)
        super.onPause()
    }

    override fun onDestroy() {
        service?.onChange = null
        unbindService(connection)
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<String>, results: IntArray) {
        reload()
    }

    private fun allowed() = checkSelfPermission(audioPermission) == PackageManager.PERMISSION_GRANTED

    private fun reload() {
        if (!allowed()) {
            message.text = "Chưa có quyền đọc nhạc.\nChạm vào đây để cấp quyền."
            message.visibility = View.VISIBLE
            return
        }
        thread {
            val songs = runCatching { Song.load(this) }.getOrDefault(emptyList())
            runOnUiThread {
                all = songs
                filter()
                service?.restore(songs)
            }
        }
    }

    private fun filter() {
        val query = Logic.plain(search.text.toString().trim())
        shown.clear()
        shown += all.filter { it.key.contains(query) }
        adapter.notifyDataSetChanged()
        message.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
        message.text = if (all.isEmpty()) "Không tìm thấy file nhạc nào trong máy." else "Không có bài phù hợp."
    }

    private fun render() {
        val s = service ?: return
        val song = s.current
        title.text = song?.let { "${it.title} – ${it.artist}" } ?: "Chưa phát bài nào"
        total.text = Logic.time(song?.duration ?: 0)
        seek.max = song?.duration ?: 0
        playButton.text = if (s.isPlaying) "⏸" else "▶"
        shuffleButton.alpha = if (s.shuffle) 1f else 0.4f
        repeatButton.alpha = if (s.repeat == Logic.REPEAT_OFF) 0.4f else 1f
        repeatButton.text = if (s.repeat == Logic.REPEAT_ONE) "🔂" else "🔁"
        adapter.notifyDataSetChanged()
        progress()
        // Chỉ cập nhật thanh tua khi đang phát và đang mở app, đỡ tốn pin
        handler.removeCallbacks(tick)
        if (visible && s.isPlaying) handler.postDelayed(tick, 500)
    }

    private fun progress() {
        if (dragging) return
        val ms = service?.position ?: 0
        seek.progress = ms
        elapsed.text = Logic.time(ms)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun text(size: Float, color: Int = Color.WHITE) = TextView(this).apply {
        textSize = size
        setTextColor(color)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this, null, android.R.attr.borderlessButtonStyle).apply {
        text = label
        textSize = 24f
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(0, dp(64), 1f)
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }

        search = EditText(this).apply {
            hint = "Tìm bài hát hoặc ca sĩ"
            setSingleLine()
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun afterTextChanged(s: Editable?) = filter()
            })
        }
        root.addView(search)

        message = text(16f, Color.LTGRAY).apply {
            maxLines = 3
            gravity = Gravity.CENTER
            setPadding(0, dp(24), 0, dp(24))
            setOnClickListener {
                if (!allowed()) {
                    startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")),
                    )
                }
            }
        }
        root.addView(message)

        adapter = object : ArrayAdapter<Song>(this, 0, shown) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val row = convertView as? LinearLayout ?: LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(4), dp(10), dp(4), dp(10))
                    addView(text(17f))
                    addView(text(13f, Color.GRAY))
                }
                val song = shown[position]
                val name = row.getChildAt(0) as TextView
                name.text = song.title
                name.setTextColor(if (song.id == service?.current?.id) Color.rgb(255, 120, 160) else Color.WHITE)
                (row.getChildAt(1) as TextView).text = "${song.artist} • ${Logic.time(song.duration)}"
                return row
            }
        }
        val list = ListView(this).apply {
            adapter = this@MainActivity.adapter
            setOnItemClickListener { _, _, position, _ -> service?.playList(shown.toList(), position) }
        }
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        title = text(16f)
        root.addView(title)

        val bar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        elapsed = text(12f, Color.LTGRAY)
        total = text(12f, Color.LTGRAY)
        seek = SeekBar(this).apply {
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                    if (fromUser) elapsed.text = Logic.time(value)
                }

                override fun onStartTrackingTouch(bar: SeekBar) {
                    dragging = true
                }

                override fun onStopTrackingTouch(bar: SeekBar) {
                    dragging = false
                    service?.seek(bar.progress)
                }
            })
        }
        bar.addView(elapsed)
        bar.addView(seek, LinearLayout.LayoutParams(0, dp(40), 1f))
        bar.addView(total)
        root.addView(bar)

        val controls = LinearLayout(this)
        shuffleButton = button("🔀") { service?.toggleShuffle() }
        repeatButton = button("🔁") { service?.cycleRepeat() }
        playButton = button("▶") { service?.toggle() }
        controls.addView(shuffleButton)
        controls.addView(button("⏮") { service?.previous() })
        controls.addView(playButton)
        controls.addView(button("⏭") { service?.next() })
        controls.addView(repeatButton)
        root.addView(controls)

        setContentView(root)
    }
}
