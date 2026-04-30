package com.musicplayer.app.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;
import android.widget.RemoteViews;

import androidx.core.app.NotificationCompat;

import android.support.v4.media.MediaMetadataCompat;
import android.support.v4.media.session.MediaSessionCompat;
import android.support.v4.media.session.PlaybackStateCompat;

import com.musicplayer.app.R;
import com.musicplayer.app.model.Song;
import com.musicplayer.app.ui.MainActivity;
import com.musicplayer.app.ui.ThemeManager;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.TimeUnit;

public class MusicService extends Service {

    private static final String TAG = "MusicService";
    public static final String CHANNEL_ID = "music_player_channel_v3";
    public static final String ACTION_PLAY_PAUSE = "com.musicplayer.ACTION_PLAY_PAUSE";
    public static final String ACTION_NEXT = "com.musicplayer.ACTION_NEXT";
    public static final String ACTION_PREV = "com.musicplayer.ACTION_PREV";
    public static final String ACTION_FF = "com.musicplayer.ACTION_FF";
    public static final String ACTION_REV = "com.musicplayer.ACTION_REV";
    public static final String ACTION_SEEK_PERCENT = "com.musicplayer.ACTION_SEEK_PERCENT";
    public static final String EXTRA_SEEK_PERCENT = "seek_percent";
    public static final String ACTION_STATE_CHANGED = "com.musicplayer.ACTION_STATE_CHANGED";

    private static final int NOTIFICATION_ID = 1;
    private static final int SEEK_OFFSET_MS = 10000;

    private final IBinder binder = new MusicBinder();
    private MediaPlayer mediaPlayer;
    private MediaSessionCompat mediaSession;
    private PlaylistRepository repository;
    private List<Song> playlist = new ArrayList<>();
    private List<Song> shuffledPlaylist = new ArrayList<>();
    private int currentIndex = 0;
    private boolean isRandom = false;
    private boolean isPrepared = false;
    // True from the moment playCurrent() is called until onPrepared fires,
    // so the UI can show a "playing" state even before MediaPlayer is ready.
    private boolean isStarting = false;
    // Declared after isPrepared/mediaPlayer/repository to avoid forward-reference error
    private final Handler notificationHandler = new Handler(Looper.getMainLooper());
    private final Runnable notificationUpdater = () -> {
        if (isPrepared && mediaPlayer != null && mediaPlayer.isPlaying()) {
            updateNotification();
            repository.savePosition(mediaPlayer.getCurrentPosition());
        }
    };

    public class MusicBinder extends Binder {
        public MusicService getService() {
            return MusicService.this;
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        repository = new PlaylistRepository(this);
        createNotificationChannel();
        setupMediaSession();
        mediaPlayer = new MediaPlayer();
        mediaPlayer.setAudioAttributes(new AudioAttributes.Builder()
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .build());
        mediaPlayer.setOnCompletionListener(mp -> onSongCompleted());
        mediaPlayer.setOnErrorListener((mp, what, extra) -> {
            Log.e(TAG, "MediaPlayer error: " + what + ", " + extra);
            isPrepared = false;
            isStarting = false;
            return false;
        });
        // Start foreground immediately with a placeholder notification
        showIdleNotification();
        // Restore the previous session
        restoreSession();
    }

    private void restoreSession() {
        if (!repository.hasPlaylist()) return;
        List<Song> saved = repository.loadPlaylist();
        if (saved.isEmpty()) return;

        playlist.clear();
        playlist.addAll(saved);
        buildShuffledPlaylist();

        isRandom = repository.loadIsRandom();

        int savedIndex = repository.loadCurrentIndex();
        int savedPosition = repository.loadPositionMs();

        // Clamp index to valid range
        currentIndex = Math.max(0, Math.min(savedIndex, getActivePlaylist().size() - 1));

        // Prepare the song but do NOT auto-play -- just seek to saved position
        Song song = getActivePlaylist().get(currentIndex);
        try {
            mediaPlayer.reset();
            mediaPlayer.setDataSource(song.getPath());
            mediaPlayer.prepareAsync();
            mediaPlayer.setOnPreparedListener(mp -> {
                isPrepared = true;
                isStarting = false;
                if (savedPosition > 0) {
                    mp.seekTo(savedPosition);
                }
                // Notify UI that playlist is restored but not playing
                updateNotification();
                broadcastStateChange();
            });
        } catch (IOException e) {
            Log.e(TAG, "Failed to restore session", e);
        }
    }

    private void showIdleNotification() {
        try {
            Intent mainIntent = new Intent(this, MainActivity.class);
            PendingIntent mainPending = PendingIntent.getActivity(this, 0, mainIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

            PendingIntent playPausePending = buildActionPendingIntent(ACTION_PLAY_PAUSE, 3);

            int notifBg = ThemeManager.getNotifBgColor(ThemeManager.getSavedThemeIndex(this));
            Notification notification = new Notification.Builder(this, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_music_note)
                    .setContentTitle("Music Player")
                    .setContentText("Ready to play")
                    .setContentIntent(mainPending)
                    .setVisibility(Notification.VISIBILITY_PUBLIC)
                    .setColorized(true)
                    .setColor(notifBg)
                    .addAction(new Notification.Action.Builder(
                            android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_play),
                            "Play", playPausePending).build())
                    .setStyle(new Notification.MediaStyle()
                            .setMediaSession((android.media.session.MediaSession.Token)
                                    mediaSession.getSessionToken().getToken())
                            .setShowActionsInCompactView(0))
                    .build();

            startForeground(NOTIFICATION_ID, notification);
        } catch (Exception e) {
            Log.e(TAG, "Failed to show idle notification", e);
            Notification fallback = new NotificationCompat.Builder(this, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_music_note)
                    .setContentTitle("Music Player")
                    .build();
            startForeground(NOTIFICATION_ID, fallback);
        }
    }

    private void setupMediaSession() {
        mediaSession = new MediaSessionCompat(this, "MusicPlayer");
        mediaSession.setCallback(new MediaSessionCompat.Callback() {
            @Override public void onPlay() { resumePlayback(); }
            @Override public void onPause() { pausePlayback(); }
            @Override public void onSkipToNext() { nextSong(); }
            @Override public void onSkipToPrevious() { previousSong(); }
            @Override public void onSeekTo(long pos) {
                seekTo((int) pos);
                // Update the playback state position so the system seekbar moves
                updatePlaybackState(isPlaying()
                        ? PlaybackStateCompat.STATE_PLAYING
                        : PlaybackStateCompat.STATE_PAUSED);
                updateNotification();
                broadcastStateChange();
            }
            @Override public void onFastForward() { fastForward(); }
            @Override public void onRewind() { rewind(); }
            @Override public void onCustomAction(String action, android.os.Bundle extras) {
                if (ACTION_REV.equals(action)) { rewind(); }
                else if (ACTION_FF.equals(action)) { fastForward(); }
            }
        });
        mediaSession.setActive(true);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && intent.getAction() != null) {
            handleAction(intent);
        }
        return START_NOT_STICKY;
    }

    private void handleAction(Intent intent) {
        String action = intent.getAction();
        if (action == null) return;
        switch (action) {
            case ACTION_PLAY_PAUSE:
                if (isPlaying()) pausePlayback(); else resumePlayback();
                break;
            case ACTION_NEXT:
                nextSong();
                break;
            case ACTION_PREV:
                previousSong();
                break;
            case ACTION_FF:
                fastForward();
                break;
            case ACTION_REV:
                rewind();
                break;
            case ACTION_SEEK_PERCENT:
                int percent = intent.getIntExtra(EXTRA_SEEK_PERCENT, -1);
                if (percent >= 0 && isPrepared) {
                    int target = (int) (mediaPlayer.getDuration() * (percent / 100.0));
                    seekTo(target);
                }
                break;
        }
    }

    public void setPlaylist(List<Song> songs, int startIndex) {
        playlist.clear();
        playlist.addAll(songs);
        buildShuffledPlaylist();
        currentIndex = startIndex;
        persistState();
        playCurrent();
    }

    private void buildShuffledPlaylist() {
        shuffledPlaylist.clear();
        shuffledPlaylist.addAll(playlist);
        Collections.shuffle(shuffledPlaylist, new Random());
    }

    private List<Song> getActivePlaylist() {
        return isRandom ? shuffledPlaylist : playlist;
    }

    public void playCurrent() {
        List<Song> active = getActivePlaylist();
        if (active.isEmpty()) return;
        if (currentIndex < 0) currentIndex = 0;
        if (currentIndex >= active.size()) currentIndex = 0;
        Song song = active.get(currentIndex);
        isPrepared = false;
        isStarting = true;
        // Broadcast immediately so the UI can show song title + playing state right away
        broadcastStateChange();
        try {
            mediaPlayer.reset();
            mediaPlayer.setDataSource(song.getPath());
            mediaPlayer.prepareAsync();
            mediaPlayer.setOnPreparedListener(mp -> {
                isPrepared = true;
                isStarting = false;
                mp.start();
                updatePlaybackState(PlaybackStateCompat.STATE_PLAYING);
                updateNotification();
                broadcastStateChange();
                persistState();
            });
        } catch (IOException e) {
            Log.e(TAG, "Error setting data source", e);
            isStarting = false;
        }
    }

    private void onSongCompleted() {
        nextSong();
    }

    public void nextSong() {
        List<Song> active = getActivePlaylist();
        if (active.isEmpty()) return;
        currentIndex = (currentIndex + 1) % active.size();
        playCurrent();
    }

    public void previousSong() {
        // If more than 3s into the song, restart it; otherwise go to previous
        if (isPrepared && mediaPlayer.getCurrentPosition() > 3000) {
            mediaPlayer.seekTo(0);
            updatePlaybackState(PlaybackStateCompat.STATE_PLAYING);
            updateNotification();
            broadcastStateChange();
            return;
        }
        List<Song> active = getActivePlaylist();
        if (active.isEmpty()) return;
        currentIndex = (currentIndex - 1 + active.size()) % active.size();
        playCurrent();
    }

    public void fastForward() {
        if (!isPrepared) return;
        int pos = Math.min(mediaPlayer.getCurrentPosition() + SEEK_OFFSET_MS, mediaPlayer.getDuration() - 500);
        mediaPlayer.seekTo(pos);
        broadcastStateChange();
    }

    public void rewind() {
        if (!isPrepared) return;
        int pos = Math.max(mediaPlayer.getCurrentPosition() - SEEK_OFFSET_MS, 0);
        mediaPlayer.seekTo(pos);
        broadcastStateChange();
    }

    public void pausePlayback() {
        isStarting = false;
        notificationHandler.removeCallbacks(notificationUpdater);
        if (isPrepared && mediaPlayer.isPlaying()) {
            mediaPlayer.pause();
            updatePlaybackState(PlaybackStateCompat.STATE_PAUSED);
            updateNotification();
            broadcastStateChange();
            persistState();
        }
    }

    public void resumePlayback() {
        if (isPrepared && !mediaPlayer.isPlaying()) {
            mediaPlayer.start();
            updatePlaybackState(PlaybackStateCompat.STATE_PLAYING);
            updateNotification();
            broadcastStateChange();
        }
    }

    public void seekTo(int positionMs) {
        if (isPrepared) {
            mediaPlayer.seekTo(positionMs);
            broadcastStateChange();
        }
    }

    public boolean isPlaying() {
        return isStarting || (isPrepared && mediaPlayer.isPlaying());
    }

    public int getCurrentPosition() {
        return isPrepared ? mediaPlayer.getCurrentPosition() : 0;
    }

    public int getDuration() {
        return isPrepared ? mediaPlayer.getDuration() : 0;
    }

    public Song getCurrentSong() {
        List<Song> active = getActivePlaylist();
        if (active.isEmpty() || currentIndex >= active.size()) return null;
        return active.get(currentIndex);
    }

    public int getCurrentIndex() { return currentIndex; }
    public void setCurrentIndex(int index) { currentIndex = index; }
    public List<Song> getPlaylist() { return getActivePlaylist(); }
    public boolean isRandom() { return isRandom; }

    public void setRandom(boolean random) {
        this.isRandom = random;
        if (random) {
            // Sync current song position in shuffled list
            Song current = getCurrentSong();
            buildShuffledPlaylist();
            if (current != null) {
                int idx = shuffledPlaylist.indexOf(current);
                if (idx >= 0) currentIndex = idx;
            }
        } else {
            // Sync back to original list position
            Song current = (shuffledPlaylist.isEmpty() || currentIndex >= shuffledPlaylist.size())
                    ? null : shuffledPlaylist.get(currentIndex);
            if (current != null) {
                int idx = playlist.indexOf(current);
                if (idx >= 0) currentIndex = idx;
            }
        }
        persistState();
        broadcastStateChange();
    }

    private void updatePlaybackState(int state) {
        long pos = isPrepared ? mediaPlayer.getCurrentPosition() : 0;

        // Build PendingIntents for the two custom actions shown in the system media widget
        PendingIntent revIntent = buildActionPendingIntent(ACTION_REV, 6);
        PendingIntent ffIntent  = buildActionPendingIntent(ACTION_FF,  7);

        PlaybackStateCompat playbackState = new PlaybackStateCompat.Builder()
                .setActions(PlaybackStateCompat.ACTION_PLAY |
                        PlaybackStateCompat.ACTION_PAUSE |
                        PlaybackStateCompat.ACTION_SKIP_TO_NEXT |
                        PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS |
                        PlaybackStateCompat.ACTION_SEEK_TO |
                        PlaybackStateCompat.ACTION_FAST_FORWARD |
                        PlaybackStateCompat.ACTION_REWIND)
                // These two custom actions appear in the bottom row of the Android
                // system media widget (positions 4 and 5, after prev/scrubber/next)
                .addCustomAction(new PlaybackStateCompat.CustomAction.Builder(
                        ACTION_REV,
                        "Rewind 10s",
                        R.drawable.ic_replay_10)
                        .setExtras(android.os.Bundle.EMPTY)
                        .build())
                .addCustomAction(new PlaybackStateCompat.CustomAction.Builder(
                        ACTION_FF,
                        "Forward 10s",
                        R.drawable.ic_forward_10)
                        .setExtras(android.os.Bundle.EMPTY)
                        .build())
                .setState(state, pos, 1.0f)
                .build();
        mediaSession.setPlaybackState(playbackState);

        // Push metadata so the system knows duration for the seekbar
        Song song = getCurrentSong();
        long duration = isPrepared ? mediaPlayer.getDuration() : 0;
        MediaMetadataCompat metadata = new MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE,
                        song != null ? song.getTitle() : "")
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST,
                        song != null ? song.getArtist() : "")
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, duration)
                .build();
        mediaSession.setMetadata(metadata);
    }

    private void broadcastStateChange() {
        sendBroadcast(new Intent(ACTION_STATE_CHANGED));
    }

    private void persistState() {
        int pos = isPrepared ? mediaPlayer.getCurrentPosition() : 0;
        repository.save(playlist, getOriginalIndex(), pos, isRandom);
    }

    /** Returns the index of the current song within the original (non-shuffled) playlist. */
    private int getOriginalIndex() {
        if (!isRandom) return currentIndex;
        Song current = getCurrentSong();
        if (current == null) return 0;
        int idx = playlist.indexOf(current);
        return idx >= 0 ? idx : 0;
    }

    private void createNotificationChannel() {
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                "Music Player",
                NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("Music playback controls");
        channel.setShowBadge(false);
        // Disable sound/vibration for a media notification
        channel.setSound(null, null);
        channel.enableVibration(false);
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(channel);
    }

    public void updateNotification() {
        Song song = getCurrentSong();
        String title = song != null ? song.getTitle() : "No song";
        String artist = song != null ? song.getArtist() : "";
        boolean playing = isPlaying();

        int position = isPrepared ? mediaPlayer.getCurrentPosition() : 0;
        int duration = isPrepared ? mediaPlayer.getDuration() : 0;
        int progress = (duration > 0) ? (int) ((position * 1000L) / duration) : 0;

        Intent mainIntent = new Intent(this, MainActivity.class);
        mainIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent mainPending = PendingIntent.getActivity(this, 0, mainIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        PendingIntent prevPending      = buildActionPendingIntent(ACTION_PREV,       1);
        PendingIntent revPending       = buildActionPendingIntent(ACTION_REV,        2);
        PendingIntent playPausePending = buildActionPendingIntent(ACTION_PLAY_PAUSE, 3);
        PendingIntent ffPending        = buildActionPendingIntent(ACTION_FF,         4);
        PendingIntent nextPending      = buildActionPendingIntent(ACTION_NEXT,       5);

        int notifBg = ThemeManager.getNotifBgColor(ThemeManager.getSavedThemeIndex(this));
        // No setCustomBigContentView -- Android 16 ignores it when colorized=true and
        // renders the inset box instead. Let the native colorized MediaStyle card render
        // all 5 actions in the bottom row, the scrubber from PlaybackState, and the
        // title/artist from contentTitle/contentText.
        Notification notification = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_music_note)
                .setContentTitle(title)
                .setContentText(artist)
                .setContentIntent(mainPending)
                .setOngoing(playing)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setColorized(true)
                .setColor(notifBg)
                .addAction(new Notification.Action.Builder(
                        android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_skip_previous),
                        "Previous", prevPending).build())
                .addAction(new Notification.Action.Builder(
                        android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_replay_10),
                        "Rewind 10s", revPending).build())
                .addAction(new Notification.Action.Builder(
                        android.graphics.drawable.Icon.createWithResource(this,
                                playing ? R.drawable.ic_pause : R.drawable.ic_play),
                        playing ? "Pause" : "Play", playPausePending).build())
                .addAction(new Notification.Action.Builder(
                        android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_forward_10),
                        "Forward 10s", ffPending).build())
                .addAction(new Notification.Action.Builder(
                        android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_skip_next),
                        "Next", nextPending).build())
                .setStyle(new Notification.MediaStyle()
                        .setMediaSession((android.media.session.MediaSession.Token)
                                mediaSession.getSessionToken().getToken())
                        .setShowActionsInCompactView(1, 2, 3))
                .build();

        startForeground(NOTIFICATION_ID, notification);
        scheduleNotificationUpdate(playing);
    }

    private RemoteViews buildPlayerView(
            String title, String artist, int progress,
            String timeCurrent, String timeTotal, int playPauseIcon,
            PendingIntent prevPending, PendingIntent revPending,
            PendingIntent playPausePending, PendingIntent ffPending,
            PendingIntent nextPending) {
        RemoteViews rv = new RemoteViews(getPackageName(), R.layout.notification_player);
        rv.setTextViewText(R.id.notif_title, title);
        rv.setTextViewText(R.id.notif_artist, artist);
        rv.setProgressBar(R.id.notif_progress, 1000, progress, false);
        rv.setTextViewText(R.id.notif_time_current, timeCurrent);
        rv.setTextViewText(R.id.notif_time_total, timeTotal);
        rv.setImageViewResource(R.id.notif_btn_play_pause, playPauseIcon);
        if (prevPending != null)      rv.setOnClickPendingIntent(R.id.notif_btn_prev,       prevPending);
        if (revPending != null)       rv.setOnClickPendingIntent(R.id.notif_btn_rev,        revPending);
        if (playPausePending != null) rv.setOnClickPendingIntent(R.id.notif_btn_play_pause, playPausePending);
        if (ffPending != null)        rv.setOnClickPendingIntent(R.id.notif_btn_ff,         ffPending);
        if (nextPending != null)      rv.setOnClickPendingIntent(R.id.notif_btn_next,       nextPending);
        tintNotifButtons(rv, 0xFFFFFFFF,
                R.id.notif_btn_prev, R.id.notif_btn_rev,
                R.id.notif_btn_play_pause, R.id.notif_btn_ff, R.id.notif_btn_next);
        return rv;
    }

    private void tintNotifButtons(RemoteViews rv, int color, int... viewIds) {
        for (int id : viewIds) {
            rv.setInt(id, "setColorFilter", color);
        }
    }

    private void scheduleNotificationUpdate(boolean playing) {
        notificationHandler.removeCallbacks(notificationUpdater);
        if (playing) {
            notificationHandler.postDelayed(notificationUpdater, 1000);
        }
    }

    private static String formatMs(int ms) {
        if (ms <= 0) return "0:00";
        long minutes = java.util.concurrent.TimeUnit.MILLISECONDS.toMinutes(ms);
        long seconds = java.util.concurrent.TimeUnit.MILLISECONDS.toSeconds(ms) % 60;
        return String.format(java.util.Locale.US, "%d:%02d", minutes, seconds);
    }

    private PendingIntent buildActionPendingIntent(String action, int requestCode) {
        Intent intent = new Intent(this, MusicService.class);
        intent.setAction(action);
        return PendingIntent.getService(this, requestCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private PendingIntent buildSeekPendingIntent(int percent, int requestCode) {
        Intent intent = new Intent(this, MusicService.class);
        intent.setAction(ACTION_SEEK_PERCENT);
        intent.putExtra(EXTRA_SEEK_PERCENT, percent);
        return PendingIntent.getService(this, requestCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    @Override
    public IBinder onBind(Intent intent) {
        // Promote to a started service so it survives activity unbind
        startService(new Intent(this, MusicService.class));
        return binder;
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        // User swiped the app away from recents -- save position and stop
        if (isPrepared) {
            repository.savePosition(mediaPlayer.getCurrentPosition());
        }
        stopForeground(true);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        notificationHandler.removeCallbacks(notificationUpdater);
        if (isPrepared && mediaPlayer != null) {
            repository.savePosition(mediaPlayer.getCurrentPosition());
        }
        if (mediaPlayer != null) {
            mediaPlayer.stop();
            mediaPlayer.release();
            mediaPlayer = null;
        }
        if (mediaSession != null) {
            mediaSession.setActive(false);
            mediaSession.release();
        }
        isPrepared = false;
        isStarting = false;
    }
}
