package com.ruby.music

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.TransitionDrawable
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
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.LinearInterpolator
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import kotlin.concurrent.thread

class MainActivity : Activity() {

    private var service: PlayerService? = null
    private var all: List<Song> = emptyList()
    private val shown = mutableListOf<Song>()
    private lateinit var playlists: Playlists

    /** Playlist đang xem, null là tất cả bài hát. */
    private var selected: String? = null
    private var dragging = false
    private var visible = false
    private var shownSong = -1L

    private val prefs by lazy { getSharedPreferences("ui", Context.MODE_PRIVATE) }
    private val tone get() = Theme.tones[prefs.getInt("tone", 1).coerceIn(Theme.tones.indices)]

    private lateinit var root: FrameLayout
    private lateinit var search: EditText
    private lateinit var tabs: LinearLayout
    private lateinit var message: TextView
    private lateinit var adapter: ArrayAdapter<Song>

    private lateinit var mini: LinearLayout
    private lateinit var miniCover: ImageView
    private lateinit var miniTitle: TextView
    private lateinit var miniArtist: TextView
    private lateinit var miniProgress: ProgressBar
    private lateinit var miniPlay: ImageButton

    private lateinit var player: LinearLayout
    private lateinit var disc: ImageView
    private lateinit var spin: ObjectAnimator
    private lateinit var bars: BarsView
    private lateinit var title: TextView
    private lateinit var artist: TextView
    private lateinit var elapsed: TextView
    private lateinit var total: TextView
    private lateinit var seek: SeekBar
    private lateinit var playButton: ImageButton
    private lateinit var shuffleButton: ImageButton
    private lateinit var repeatButton: ImageButton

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
        playlists = Playlists(this)
        selected = savedInstanceState?.getString("playlist")
        buildUi()
        applyTone()
        showTabs()
        if (savedInstanceState?.getBoolean("player") == true) player.visibility = View.VISIBLE
        bindService(Intent(this, PlayerService::class.java), connection, Context.BIND_AUTO_CREATE)
        if (!allowed()) {
            val wanted = mutableListOf(audioPermission)
            if (Build.VERSION.SDK_INT >= 33) wanted += Manifest.permission.POST_NOTIFICATIONS
            requestPermissions(wanted.toTypedArray(), 1)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("playlist", selected)
        outState.putBoolean("player", player.visibility == View.VISIBLE)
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
        spin.pause()
        bars.playing = false
        super.onPause()
    }

    override fun onDestroy() {
        service?.onChange = null
        unbindService(connection)
        spin.cancel()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (player.visibility == View.VISIBLE) closePlayer()
        else @Suppress("DEPRECATION") super.onBackPressed()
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
        val playlist = playlists.find(selected)
        val source = if (playlist == null) all else {
            val byId = all.associateBy { it.id }
            playlist.songs.mapNotNull { byId[it] }
        }
        shown.clear()
        shown += source.filter { it.key.contains(query) }
        adapter.notifyDataSetChanged()
        if (!allowed()) return
        message.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
        message.text = when {
            all.isEmpty() -> "Không tìm thấy file nhạc nào trong máy."
            source.isEmpty() -> "Playlist đang trống.\nVào Tất cả, giữ vào một bài để thêm."
            else -> "Không có bài phù hợp."
        }
    }

    // ----- Playlist -----

    private fun showTabs() {
        tabs.removeAllViews()
        if (playlists.find(selected) == null) selected = null
        fun chip(label: String, active: Boolean, onClick: () -> Unit) = text(14f).apply {
            text = label
            setPadding(dp(16), dp(8), dp(16), dp(8))
            setTextColor(if (active) Color.BLACK else Color.WHITE)
            background = rounded(if (active) Theme.ACCENT else Color.argb(36, 255, 255, 255), 20)
            setOnClickListener { onClick() }
            tabs.addView(this, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
        }
        fun open(name: String?) {
            selected = name
            showTabs()
            filter()
        }
        chip("Tất cả", selected == null) { open(null) }
        playlists.all.forEach { list ->
            chip(list.name, list.name == selected) { open(list.name) }.setOnLongClickListener {
                editPlaylist(list.name)
                true
            }
        }
        chip("+ Playlist", false) { askName("Playlist mới", "") { if (playlists.create(it)) open(it) else taken() } }
    }

    private fun taken() = toast("Tên trống hoặc đã có")

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    private fun askName(heading: String, old: String, done: (String) -> Unit) {
        val input = EditText(this).apply {
            setSingleLine()
            setText(old)
            setSelection(old.length)
            hint = "Tên playlist"
        }
        val box = FrameLayout(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(input)
        }
        AlertDialog.Builder(this)
            .setTitle(heading)
            .setView(box)
            .setPositiveButton("Lưu") { _, _ -> done(input.text.toString().trim()) }
            .setNegativeButton("Hủy", null)
            .show()
        input.requestFocus()
    }

    private fun editPlaylist(name: String) {
        AlertDialog.Builder(this)
            .setTitle(name)
            .setItems(arrayOf("Đổi tên", "Xóa playlist")) { _, which ->
                if (which == 0) {
                    askName("Đổi tên playlist", name) {
                        if (it == name) return@askName
                        if (!playlists.rename(name, it)) return@askName taken()
                        if (selected == name) selected = it
                        showTabs()
                    }
                } else {
                    AlertDialog.Builder(this)
                        .setMessage("Xóa playlist \"$name\"? File nhạc vẫn còn trong máy.")
                        .setPositiveButton("Xóa") { _, _ ->
                            playlists.delete(name)
                            showTabs()
                            filter()
                        }
                        .setNegativeButton("Hủy", null)
                        .show()
                }
            }
            .show()
    }

    private fun songMenu(song: Song) {
        val current = selected
        val names = playlists.all.map { it.name }.filter { it != current }
        val items = names.map { "Thêm vào $it" }.toMutableList()
        items += "Thêm vào playlist mới…"
        if (current != null) items += "Xóa khỏi $current"
        AlertDialog.Builder(this)
            .setTitle(song.title)
            .setItems(items.toTypedArray()) { _, which ->
                when {
                    which < names.size -> {
                        playlists.add(names[which], song.id)
                        toast("Đã thêm vào ${names[which]}")
                    }
                    which == names.size -> askName("Playlist mới", "") {
                        if (!playlists.create(it)) return@askName taken()
                        playlists.add(it, song.id)
                        showTabs()
                        toast("Đã thêm vào $it")
                    }
                    else -> {
                        playlists.remove(current!!, song.id)
                        filter()
                    }
                }
            }
            .show()
    }

    // ----- Giao diện đang phát -----

    private fun render() {
        val s = service ?: return
        val song = s.current
        mini.visibility = if (song == null) View.GONE else View.VISIBLE
        if (song == null) closePlayer()
        if ((song?.id ?: -1L) != shownSong) {
            shownSong = song?.id ?: -1L
            showSong(song)
        }
        total.text = Logic.time(song?.duration ?: 0)
        seek.max = song?.duration ?: 0
        miniProgress.max = song?.duration ?: 0
        val icon = if (s.isPlaying) R.drawable.ic_pause else R.drawable.ic_play
        playButton.setImageResource(icon)
        miniPlay.setImageResource(icon)
        tint(shuffleButton, s.shuffle)
        tint(repeatButton, s.repeat != Logic.REPEAT_OFF)
        repeatButton.setImageResource(
            if (s.repeat == Logic.REPEAT_ONE) R.drawable.ic_repeat_one else R.drawable.ic_repeat,
        )
        adapter.notifyDataSetChanged()
        progress()
        animatePlaying()
    }

    /** Hiệu ứng và thanh tua chỉ chạy khi đang phát và đang mở app, đỡ tốn pin. */
    private fun animatePlaying() {
        val playing = visible && service?.isPlaying == true
        if (playing && player.visibility == View.VISIBLE) {
            if (spin.isPaused) spin.resume() else if (!spin.isStarted) spin.start()
        } else {
            spin.pause()
        }
        bars.playing = playing
        handler.removeCallbacks(tick)
        if (playing) handler.postDelayed(tick, 500)
    }

    private fun showSong(song: Song?) {
        miniTitle.text = song?.title.orEmpty()
        miniArtist.text = song?.artist.orEmpty()
        title.text = song?.title.orEmpty()
        artist.text = song?.artist.orEmpty()
        spin.cancel()
        disc.rotation = 0f
        if (song == null) return
        showCover(miniCover, song, Covers.SMALL)
        showCover(disc, song, Covers.LARGE)
        Covers.load(this, song, Covers.LARGE) { if (shownSong == song.id) blend(it) }
        // Đĩa phóng to nhẹ khi đổi bài
        disc.scaleX = 0.85f
        disc.scaleY = 0.85f
        disc.alpha = 0f
        disc.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(350).start()
    }

    /** Nền màn hình phát ngả theo màu ảnh bìa nhưng vẫn giữ tối. */
    private fun blend(cover: Bitmap?) {
        var top = tone.top
        if (cover != null) {
            val color = Bitmap.createScaledBitmap(cover, 1, 1, true).getPixel(0, 0)
            top = Color.rgb(Color.red(color) / 2, Color.green(color) / 2, Color.blue(color) / 2)
        }
        val next = Theme.gradient(top, tone.bottom)
        val previous: Drawable = (player.background as? TransitionDrawable)?.getDrawable(1)
            ?: player.background ?: ColorDrawable(Color.BLACK)
        val fade = TransitionDrawable(arrayOf(previous, next))
        player.background = fade
        fade.startTransition(500)
    }

    private fun showCover(view: ImageView, song: Song, size: Int) {
        view.tag = song.id
        val cached = Covers.cached(song.id, size)
        if (cached != null) return setCover(view, cached)
        setCover(view, null)
        Covers.load(this, song, size) { if (view.tag == song.id && it != null) setCover(view, it) }
    }

    private fun setCover(view: ImageView, bitmap: Bitmap?) {
        if (bitmap == null) {
            // Bài không có ảnh bìa: hiện nốt nhạc
            view.scaleType = ImageView.ScaleType.FIT_CENTER
            view.setImageResource(R.drawable.ic_note)
            val pad = view.layoutParams.width / 4
            view.setPadding(pad, pad, pad, pad)
        } else {
            view.scaleType = ImageView.ScaleType.CENTER_CROP
            view.setPadding(0, 0, 0, 0)
            view.setImageBitmap(bitmap)
        }
    }

    private fun progress() {
        if (dragging) return
        val ms = service?.position ?: 0
        seek.progress = ms
        miniProgress.progress = ms
        elapsed.text = Logic.time(ms)
    }

    private fun openPlayer() {
        player.visibility = View.VISIBLE
        player.translationY = root.height.toFloat()
        player.animate().translationY(0f).setDuration(280).withEndAction(null).start()
        animatePlaying()
    }

    private fun closePlayer() {
        if (player.visibility != View.VISIBLE) return
        player.animate().translationY(root.height.toFloat()).setDuration(220).withEndAction {
            player.visibility = View.GONE
            player.translationY = 0f
            animatePlaying()
        }.start()
    }

    private fun chooseTone() {
        AlertDialog.Builder(this)
            .setTitle("Tông nền")
            .setSingleChoiceItems(Theme.tones.map { it.name }.toTypedArray(), Theme.tones.indexOf(tone)) { dialog, which ->
                prefs.edit().putInt("tone", which).apply()
                applyTone()
                shownSong = -1
                render()
                dialog.dismiss()
            }
            .show()
    }

    private fun applyTone() {
        root.background = Theme.gradient(tone.top, tone.bottom)
        player.background = Theme.gradient(tone.top, tone.bottom)
        mini.background = rounded(Color.argb(40, 255, 255, 255), 16)
        window.statusBarColor = tone.top
        window.navigationBarColor = tone.bottom
    }

    // ----- Dựng giao diện -----

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun text(size: Float, color: Int = Color.WHITE) = TextView(this).apply {
        textSize = size
        setTextColor(color)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun image(size: Int, corner: Int) = ImageView(this).apply {
        layoutParams = LinearLayout.LayoutParams(size, size)
        background = rounded(Color.argb(36, 255, 255, 255), 0)
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, dp(corner).toFloat())
            }
        }
        clipToOutline = true
    }

    private fun tint(button: ImageButton, active: Boolean) {
        button.imageTintList = ColorStateList.valueOf(if (active) Theme.ACCENT else Color.argb(110, 255, 255, 255))
    }

    /** Nút biểu tượng, thu nhỏ nhẹ khi nhấn. */
    private fun button(icon: Int, label: String, size: Int = 52, onClick: () -> Unit) = ImageButton(this).apply {
        setImageResource(icon)
        contentDescription = label
        scaleType = ImageView.ScaleType.FIT_CENTER
        setPadding(dp(size / 4), dp(size / 4), dp(size / 4), dp(size / 4))
        val ripple = TypedValue()
        theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true)
        setBackgroundResource(ripple.resourceId)
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
        setOnClickListener { onClick() }
        setOnTouchListener { view, event ->
            val down = event.actionMasked == MotionEvent.ACTION_DOWN
            if (down || event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                val scale = if (down) 0.85f else 1f
                view.animate().scaleX(scale).scaleY(scale).setDuration(90).start()
            }
            false
        }
    }

    private fun buildUi() {
        root = FrameLayout(this)
        root.addView(buildLibrary())
        player = buildPlayer()
        root.addView(player)
        setContentView(root)
    }

    private fun buildLibrary(): View {
        val library = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }

        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        search = EditText(this).apply {
            hint = "Tìm bài hát hoặc ca sĩ"
            setSingleLine()
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun afterTextChanged(s: Editable?) = filter()
            })
        }
        top.addView(search, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(button(R.drawable.ic_palette, "Đổi tông nền", 48) { chooseTone() })
        library.addView(top)

        tabs = LinearLayout(this)
        val scroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(0, dp(8), 0, dp(8))
            addView(tabs)
        }
        library.addView(scroll)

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
        library.addView(message)

        adapter = object : ArrayAdapter<Song>(this, 0, shown) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val row = convertView as? LinearLayout ?: LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(4), dp(8), dp(4), dp(8))
                    addView(image(dp(48), 10))
                    addView(
                        LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL
                            setPadding(dp(12), 0, 0, 0)
                            addView(text(16f))
                            addView(text(13f, Color.GRAY))
                        },
                        LinearLayout.LayoutParams(0, -2, 1f),
                    )
                }
                val song = shown[position]
                showCover(row.getChildAt(0) as ImageView, song, Covers.SMALL)
                val texts = row.getChildAt(1) as LinearLayout
                val name = texts.getChildAt(0) as TextView
                name.text = song.title
                name.setTextColor(if (song.id == service?.current?.id) Theme.ACCENT else Color.WHITE)
                (texts.getChildAt(1) as TextView).text = "${song.artist} • ${Logic.time(song.duration)}"
                return row
            }
        }
        val list = ListView(this).apply {
            adapter = this@MainActivity.adapter
            divider = null
            setOnItemClickListener { _, _, position, _ -> service?.playList(shown.toList(), position) }
            setOnItemLongClickListener { _, _, position, _ ->
                songMenu(shown[position])
                true
            }
        }
        library.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))

        // Thanh phát thu gọn, chạm để mở màn hình lớn
        mini = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(6), dp(4))
            visibility = View.GONE
            setOnClickListener { openPlayer() }
        }
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        miniCover = image(dp(48), 10)
        row.addView(miniCover)
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, dp(8), 0)
        }
        miniTitle = text(15f)
        miniArtist = text(12f, Color.LTGRAY)
        texts.addView(miniTitle)
        texts.addView(miniArtist)
        row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        miniPlay = button(R.drawable.ic_play, "Phát hoặc tạm dừng", 48) { service?.toggle() }
        row.addView(miniPlay)
        row.addView(button(R.drawable.ic_next, "Bài sau", 48) { service?.next() })
        mini.addView(row)
        miniProgress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        mini.addView(miniProgress, LinearLayout.LayoutParams(-1, dp(6)))
        library.addView(mini)
        return library
    }

    private fun buildPlayer(): LinearLayout {
        val view = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(8), dp(20), dp(16))
            visibility = View.GONE
            isClickable = true
        }
        view.addView(
            button(R.drawable.ic_down, "Thu gọn", 48) { closePlayer() },
            LinearLayout.LayoutParams(dp(48), dp(48)).apply { gravity = Gravity.START },
        )

        val metrics = resources.displayMetrics
        val size = minOf(metrics.widthPixels * 3 / 4, metrics.heightPixels * 2 / 5)
        disc = image(size, 0)
        // Đĩa tròn
        disc.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setOval(0, 0, view.width, view.height)
        }
        val middle = FrameLayout(this)
        middle.addView(disc, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
        view.addView(middle, LinearLayout.LayoutParams(-1, 0, 1f))
        spin = ObjectAnimator.ofFloat(disc, View.ROTATION, 0f, 360f).apply {
            duration = 20_000
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
        }

        bars = BarsView(this)
        view.addView(bars, LinearLayout.LayoutParams(-1, dp(36)))

        // Tên dài thì chạy chữ
        title = text(20f).apply {
            gravity = Gravity.CENTER
            ellipsize = TextUtils.TruncateAt.MARQUEE
            marqueeRepeatLimit = -1
            setSingleLine()
            isSelected = true
            setPadding(0, dp(12), 0, dp(4))
        }
        artist = text(14f, Color.LTGRAY).apply { gravity = Gravity.CENTER }
        view.addView(title, LinearLayout.LayoutParams(-1, -2))
        view.addView(artist, LinearLayout.LayoutParams(-1, -2))

        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }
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
        view.addView(bar, LinearLayout.LayoutParams(-1, -2))

        val controls = LinearLayout(this).apply { gravity = Gravity.CENTER }
        shuffleButton = button(R.drawable.ic_shuffle, "Ngẫu nhiên") { service?.toggleShuffle() }
        repeatButton = button(R.drawable.ic_repeat, "Lặp lại") { service?.cycleRepeat() }
        playButton = button(R.drawable.ic_play, "Phát hoặc tạm dừng", 72) { service?.toggle() }
        playButton.background = rounded(Theme.ACCENT, 36)
        controls.addView(shuffleButton)
        controls.addView(button(R.drawable.ic_previous, "Bài trước") { service?.previous() })
        controls.addView(playButton)
        controls.addView(button(R.drawable.ic_next, "Bài sau") { service?.next() })
        controls.addView(repeatButton)
        view.addView(controls, LinearLayout.LayoutParams(-1, -2))
        return view
    }
}
