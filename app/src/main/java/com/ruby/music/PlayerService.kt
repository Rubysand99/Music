package com.ruby.music

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.MediaPlayer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Binder
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

class PlayerService : Service() {

    inner class LocalBinder : Binder() {
        val service: PlayerService get() = this@PlayerService
    }

    var songs: List<Song> = emptyList()
        private set
    private var order: List<Int> = emptyList()
    private var pos = -1
    var shuffle = false
        private set
    var repeat = Logic.REPEAT_OFF
        private set

    private var player: MediaPlayer? = null
    private var prepared = false
    private var wantPlay = false
    private var resumeOnFocus = false
    private var errors = 0
    /** Chỉ hiện thông báo sau khi người dùng đã bấm phát. */
    private var active = false
    private var startAt = 0
    private val prefs by lazy { getSharedPreferences("state", Context.MODE_PRIVATE) }

    /** Màn hình đăng ký để cập nhật giao diện. */
    var onChange: (() -> Unit)? = null

    val current: Song? get() = order.getOrNull(pos)?.let { songs.getOrNull(it) }
    val isPlaying: Boolean get() = wantPlay
    val position: Int get() = if (prepared) player?.currentPosition ?: 0 else startAt

    private lateinit var session: MediaSession
    private lateinit var audio: AudioManager

    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    private val focusRequest by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attributes)
            // Không để hệ thống tự giảm tiếng khi có thông báo. App nhận CAN_DUCK và bỏ qua.
            .setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener { change ->
                when (change) {
                    AudioManager.AUDIOFOCUS_LOSS -> pause()
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> if (wantPlay) {
                        pause()
                        resumeOnFocus = true
                    }
                    AudioManager.AUDIOFOCUS_GAIN -> if (resumeOnFocus) play()
                }
            }
            .build()
    }

    // Rút tai nghe hoặc ngắt Bluetooth thì tạm dừng
    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = pause()
    }

    override fun onCreate() {
        super.onCreate()
        shuffle = prefs.getBoolean("shuffle", false)
        repeat = prefs.getInt("repeat", Logic.REPEAT_OFF)
        audio = getSystemService(AudioManager::class.java)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Đang phát nhạc", NotificationManager.IMPORTANCE_LOW),
        )
        session = MediaSession(this, "Music").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = play()
                override fun onPause() = pause()
                override fun onSkipToNext() = next()
                override fun onSkipToPrevious() = previous()
                override fun onSeekTo(pos: Long) = seek(pos.toInt())
                override fun onStop() = close()
                override fun onCustomAction(action: String, extras: android.os.Bundle?) {
                    if (action == ACTION_CLOSE) close()
                }
            })
            isActive = true
        }
        ContextCompat.registerReceiver(
            this, noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    override fun onBind(intent: Intent?): IBinder = LocalBinder()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Phải gọi startForeground ngay sau startForegroundService
        if (current != null) showNotification()
        when (intent?.action) {
            ACTION_TOGGLE -> toggle()
            ACTION_NEXT -> next()
            ACTION_PREVIOUS -> previous()
            ACTION_CLOSE -> close()
        }
        if (current == null) stopSelf()
        return START_NOT_STICKY
    }

    fun playList(list: List<Song>, index: Int) {
        songs = list
        order = Logic.order(list.size, index, shuffle)
        pos = order.indexOf(index)
        errors = 0
        load()
    }

    /** Mở lại app thì nạp sẵn bài đang nghe dở, chưa phát. */
    fun restore(list: List<Song>) {
        if (current != null) return
        val id = prefs.getLong("song", -1)
        val byId = list.associateBy { it.id }
        val saved = prefs.getString("queue", "").orEmpty().split(',').mapNotNull { byId[it.toLongOrNull()] }
        val queue = if (saved.any { it.id == id }) saved else list
        val index = queue.indexOfFirst { it.id == id }
        if (index < 0) return
        songs = queue
        order = Logic.order(queue.size, index, shuffle)
        pos = order.indexOf(index)
        load(autoPlay = false, from = prefs.getInt("position", 0))
    }

    private fun save() {
        val song = current ?: return
        prefs.edit()
            .putLong("song", song.id)
            .putString("queue", songs.joinToString(",") { it.id.toString() })
            .putInt("position", position)
            .putBoolean("shuffle", shuffle)
            .putInt("repeat", repeat)
            .apply()
    }

    private fun load(autoPlay: Boolean = true, from: Int = 0) {
        val song = current ?: return
        player?.release()
        prepared = false
        wantPlay = false
        startAt = from
        player = MediaPlayer().apply {
            setAudioAttributes(attributes)
            setWakeMode(applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
            setOnPreparedListener {
                prepared = true
                errors = 0
                if (startAt > 0) it.seekTo(startAt)
                startAt = 0
                if (wantPlay) it.start()
                update()
                save()
            }
            setOnCompletionListener { completed() }
            setOnErrorListener { _, _, _ -> failed(); true }
        }
        try {
            player?.setDataSource(this, song.uri)
            player?.prepareAsync()
        } catch (e: Exception) {
            failed()
            return
        }
        if (autoPlay) play() else update()
    }

    /** File hỏng thì bỏ qua, nhưng không lặp mãi khi mọi file đều hỏng. */
    private fun failed() {
        val resume = wantPlay
        prepared = false
        errors++
        val next = Logic.step(pos, order.size, 1, repeat)
        if (next != null && errors < minOf(order.size, 5)) {
            pos = next
            load(autoPlay = resume)
        } else {
            pause()
        }
    }

    private fun completed() {
        if (repeat == Logic.REPEAT_ONE) {
            play()
            return
        }
        val next = Logic.step(pos, order.size, 1, repeat)
        if (next == null) {
            pause()
            seek(0)
        } else {
            pos = next
            load()
        }
    }

    fun toggle() = if (wantPlay) pause() else play()

    fun play() {
        if (current == null) return
        resumeOnFocus = false
        if (audio.requestAudioFocus(focusRequest) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
        wantPlay = true
        active = true
        if (prepared) player?.start()
        try {
            ContextCompat.startForegroundService(this, Intent(this, PlayerService::class.java))
        } catch (e: IllegalStateException) {
            // Đang ở nền và hệ thống không cho khởi động lại: dịch vụ vẫn phát tiếp
        }
        update()
    }

    fun pause() {
        resumeOnFocus = false
        wantPlay = false
        if (prepared) player?.pause()
        save()
        update()
    }

    fun next() = skip(1)

    fun previous() {
        // Đã nghe quá 3 giây thì quay về đầu bài
        if (position > 3000) seek(0) else skip(-1)
    }

    private fun skip(delta: Int) {
        // Bấm nút thì luôn quay vòng, kể cả khi tắt lặp
        pos = Logic.step(pos, order.size, delta, Logic.REPEAT_ALL) ?: return
        load()
    }

    fun seek(ms: Int) {
        if (prepared) player?.seekTo(ms)
        update()
    }

    fun toggleShuffle() {
        shuffle = !shuffle
        val index = order.getOrNull(pos)
        if (index != null) {
            order = Logic.order(songs.size, index, shuffle)
            pos = order.indexOf(index)
        }
        save()
        update()
    }

    fun cycleRepeat() {
        repeat = (repeat + 1) % 3
        save()
        update()
    }

    private fun close() {
        pause()
        player?.release()
        player = null
        prepared = false
        pos = -1
        active = false
        startAt = 0
        audio.abandonAudioFocusRequest(focusRequest)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
        onChange?.invoke()
    }

    private fun update() {
        val song = current ?: return
        val art = Covers.cached(song.id, Covers.MEDIUM)
        if (art == null) {
            Covers.load(this, song, Covers.MEDIUM) { if (it != null && current?.id == song.id) update() }
        }
        session.setMetadata(
            MediaMetadata.Builder()
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art)
                .putString(MediaMetadata.METADATA_KEY_TITLE, song.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, song.artist)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, song.duration.toLong())
                .build(),
        )
        val state = if (wantPlay) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                        PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SEEK_TO or
                        PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackState.ACTION_STOP,
                )
                .addCustomAction(ACTION_CLOSE, "Tắt", android.R.drawable.ic_menu_close_clear_cancel)
                .setState(state, position.toLong(), if (wantPlay) 1f else 0f)
                .build(),
        )
        showNotification()
        onChange?.invoke()
    }

    private fun showNotification() {
        val song = current ?: return
        if (!active) return
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        fun action(icon: Int, label: String, name: String): Notification.Action {
            val intent = PendingIntent.getService(
                this, name.hashCode(), Intent(this, PlayerService::class.java).setAction(name),
                PendingIntent.FLAG_IMMUTABLE,
            )
            return Notification.Action.Builder(Icon.createWithResource(this, icon), label, intent).build()
        }
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_note)
            .setContentTitle(song.title)
            .setContentText(song.artist)
            .setContentIntent(open)
            .setLargeIcon(Covers.cached(song.id, Covers.MEDIUM))
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(action(android.R.drawable.ic_media_previous, "Bài trước", ACTION_PREVIOUS))
            .addAction(
                if (wantPlay) action(android.R.drawable.ic_media_pause, "Tạm dừng", ACTION_TOGGLE)
                else action(android.R.drawable.ic_media_play, "Phát", ACTION_TOGGLE),
            )
            .addAction(action(android.R.drawable.ic_media_next, "Bài sau", ACTION_NEXT))
            .addAction(action(android.R.drawable.ic_menu_close_clear_cancel, "Tắt", ACTION_CLOSE))
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2),
            )
            .build()
        try {
            ServiceCompat.startForeground(this, 1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } catch (e: IllegalStateException) {
            // Hệ thống không cho bật lại từ nền: chỉ cập nhật thông báo
            getSystemService(NotificationManager::class.java).notify(1, notification)
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!wantPlay) close()
    }

    override fun onDestroy() {
        save()
        unregisterReceiver(noisy)
        player?.release()
        player = null
        session.release()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "playback"
        private const val ACTION_TOGGLE = "com.ruby.music.TOGGLE"
        private const val ACTION_NEXT = "com.ruby.music.NEXT"
        private const val ACTION_PREVIOUS = "com.ruby.music.PREVIOUS"
        private const val ACTION_CLOSE = "com.ruby.music.CLOSE"
    }
}
