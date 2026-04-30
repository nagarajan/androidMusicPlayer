package com.musicplayer.app.ui;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AnimationUtils;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.widget.ImageViewCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.musicplayer.app.R;
import com.musicplayer.app.databinding.ActivityMainBinding;
import com.musicplayer.app.model.Song;
import com.musicplayer.app.service.MusicService;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

public class MainActivity extends AppCompatActivity {

    private ActivityMainBinding binding;
    private MusicService musicService;
    private boolean serviceBound = false;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable progressUpdater;
    private PlaylistAdapter playlistAdapter;
    private final List<Song> playlistItems = new ArrayList<>();

    private final ServiceConnection serviceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            MusicService.MusicBinder binder = (MusicService.MusicBinder) service;
            musicService = binder.getService();
            serviceBound = true;
            refreshUI();
            startProgressUpdater();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            serviceBound = false;
        }
    };

    private final BroadcastReceiver stateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            handler.post(() -> refreshUI());
        }
    };

    private final ActivityResultLauncher<Intent> fileBrowserLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                    Intent data = result.getData();
                    String folder = data.getStringExtra(FileBrowserActivity.EXTRA_SELECTED_FOLDER);
                    String file = data.getStringExtra(FileBrowserActivity.EXTRA_SELECTED_FILE);
                    if (folder != null) {
                        loadFolderAndPlay(folder, file);
                    }
                }
            });

    private final ActivityResultLauncher<String[]> permissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), grants -> {
                boolean allGranted = true;
                for (boolean v : grants.values()) {
                    if (!v) { allGranted = false; break; }
                }
                if (allGranted) {
                    openFileBrowser();
                } else {
                    Toast.makeText(this, "Storage permission is required to browse files", Toast.LENGTH_LONG).show();
                }
            });

    private final ActivityResultLauncher<String> notificationPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (!granted) {
                    Toast.makeText(this,
                            "Notification permission denied - media controls won't appear in the status bar",
                            Toast.LENGTH_LONG).show();
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.applyTheme(this);
        super.onCreate(savedInstanceState);
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        setSupportActionBar(binding.toolbar);
        if (getSupportActionBar() != null) getSupportActionBar().setTitle("Music Player");

        applyThemeToViews();
        setupPlaylist();
        setupControls();
        requestNotificationPermission();
        startAndBindService();
    }

    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
            }
        }
    }

    private void applyThemeToViews() {
        int accent = resolveThemeColor(R.attr.colorAccentMain);
        int onAccent = resolveThemeColor(R.attr.colorOnAccent);
        int textPrimary = resolveThemeColor(R.attr.colorTextPrimary);
        int bgPrimary = resolveThemeColor(R.attr.colorBgPrimary);

        // SeekBar
        binding.seekBar.setProgressTintList(ColorStateList.valueOf(accent));
        binding.seekBar.setThumbTintList(ColorStateList.valueOf(accent));

        // Shuffle icon tint (accent color, dimmed when off)
        ImageViewCompat.setImageTintList(binding.btnShuffle, ColorStateList.valueOf(accent));

        // Control buttons icon tint
        ColorStateList controlTint = ColorStateList.valueOf(textPrimary);
        ImageViewCompat.setImageTintList(binding.btnPrev, controlTint);
        ImageViewCompat.setImageTintList(binding.btnRev, controlTint);
        ImageViewCompat.setImageTintList(binding.btnFf, controlTint);
        ImageViewCompat.setImageTintList(binding.btnNext, controlTint);

        // Play/pause button: set the oval background color to the accent
        try {
            android.graphics.drawable.RippleDrawable ripple =
                    (android.graphics.drawable.RippleDrawable) binding.btnPlayPause.getBackground();
            // Find the oval layer (skip the mask layer at android.id.mask)
            for (int i = 0; i < ripple.getNumberOfLayers(); i++) {
                android.graphics.drawable.Drawable layer = ripple.getDrawable(i);
                if (layer instanceof android.graphics.drawable.GradientDrawable) {
                    ((android.graphics.drawable.GradientDrawable) layer).setColor(accent);
                    break;
                }
            }
        } catch (Exception ignored) {}

        // Update play/pause icon tint to match onAccent color
        updatePlayPauseButton(serviceBound && musicService != null && musicService.isPlaying());

        // Open folder button stroke + text color
        binding.btnOpenFolder.setStrokeColor(ColorStateList.valueOf(accent));
        binding.btnOpenFolder.setTextColor(accent);
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_main, menu);
        // Tint the palette icon with the current theme's accent color
        MenuItem item = menu.findItem(R.id.action_theme);
        if (item != null && item.getIcon() != null) {
            int accent = resolveThemeColor(com.google.android.material.R.attr.colorPrimary);
            item.getIcon().setTint(accent);
        }
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == R.id.action_theme) {
            showThemePicker();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private int resolveThemeColor(int attr) {
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(attr, tv, true);
        return tv.data;
    }

    private void showThemePicker() {
        int currentIndex = ThemeManager.getSavedThemeIndex(this);
        View dialogView = LayoutInflater.from(this)
                .inflate(R.layout.dialog_theme_picker, null);
        RecyclerView rv = dialogView.findViewById(R.id.recycler_themes);
        rv.setLayoutManager(new LinearLayoutManager(this));

        AlertDialog dialog = new AlertDialog.Builder(this, resolveDialogTheme())
                .setTitle("Choose Theme")
                .setView(dialogView)
                .setNegativeButton("Cancel", null)
                .create();

        ThemePickerAdapter adapter = new ThemePickerAdapter(currentIndex, index -> {
            if (index != ThemeManager.getSavedThemeIndex(this)) {
                ThemeManager.saveThemeIndex(this, index);
                dialog.dismiss();
                recreate();
            } else {
                dialog.dismiss();
            }
        });
        rv.setAdapter(adapter);
        dialog.show();
    }

    private int resolveDialogTheme() {
        // Use a light or dark dialog style based on current theme
        int idx = ThemeManager.getSavedThemeIndex(this);
        return ThemeManager.THEME_IS_DARK[idx]
                ? com.google.android.material.R.style.ThemeOverlay_MaterialComponents_Dark
                : com.google.android.material.R.style.ThemeOverlay_MaterialComponents_Light;
    }

    private void setupPlaylist() {
        playlistAdapter = new PlaylistAdapter(playlistItems, position -> {
            if (serviceBound) {
                musicService.setCurrentIndex(position);
                musicService.playCurrent();
            }
        });
        binding.recyclerPlaylist.setLayoutManager(new LinearLayoutManager(this));
        binding.recyclerPlaylist.setAdapter(playlistAdapter);
    }

    private void setupControls() {
        binding.btnOpenFolder.setOnClickListener(v -> checkPermissionsAndBrowse());

        binding.btnPrev.setOnClickListener(v -> {
            animateControlButton(binding.btnPrev);
            if (serviceBound) musicService.previousSong();
        });
        binding.btnRev.setOnClickListener(v -> {
            animateControlButton(binding.btnRev);
            if (serviceBound) musicService.rewind();
        });
        binding.btnPlayPause.setOnClickListener(v -> {
            if (!serviceBound) return;
            binding.btnPlayPause.startAnimation(
                    AnimationUtils.loadAnimation(this, R.anim.scale_down_up));
            if (musicService.isPlaying()) {
                musicService.pausePlayback();
            } else {
                musicService.resumePlayback();
            }
            updatePlayPauseButton(musicService.isPlaying());
        });
        binding.btnFf.setOnClickListener(v -> {
            animateControlButton(binding.btnFf);
            if (serviceBound) musicService.fastForward();
        });
        binding.btnNext.setOnClickListener(v -> {
            animateControlButton(binding.btnNext);
            if (serviceBound) musicService.nextSong();
        });

        binding.btnShuffle.setOnClickListener(v -> {
            animateControlButton(binding.btnShuffle);
            if (!serviceBound) return;
            boolean newState = !musicService.isRandom();
            musicService.setRandom(newState);
            updateShuffleButton(newState);
            refreshPlaylistUI();
        });

        binding.seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser && serviceBound) {
                    musicService.seekTo(progress);
                }
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
    }

    private void startAndBindService() {
        Intent intent = new Intent(this, MusicService.class);
        // Use BIND_AUTO_CREATE so the service is created if not running.
        // The service calls startForeground() itself in onCreate(), avoiding the
        // ForegroundServiceDidNotStartInTimeException that occurs when the Activity
        // calls startForegroundService() and the service takes too long to call startForeground().
        bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE);
    }

    private void checkPermissionsAndBrowse() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_AUDIO)
                    == PackageManager.PERMISSION_GRANTED) {
                openFileBrowser();
            } else {
                permissionLauncher.launch(new String[]{Manifest.permission.READ_MEDIA_AUDIO});
            }
        } else {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE)
                    == PackageManager.PERMISSION_GRANTED) {
                openFileBrowser();
            } else {
                permissionLauncher.launch(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE});
            }
        }
    }

    private void openFileBrowser() {
        Intent intent = new Intent(this, FileBrowserActivity.class);
        fileBrowserLauncher.launch(intent);
    }

    private void loadFolderAndPlay(String folderPath, String selectedFilePath) {
        List<Song> songs = new ArrayList<>();
        File folder = new File(folderPath);
        File[] files = folder.listFiles();
        if (files != null) {
            java.util.Arrays.sort(files, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
            for (File f : files) {
                if (f.isFile() && isAudioFile(f)) {
                    Song s = loadSongMetadata(f.getAbsolutePath());
                    songs.add(s);
                }
            }
        }

        if (songs.isEmpty()) {
            Toast.makeText(this, "No audio files found in folder", Toast.LENGTH_SHORT).show();
            return;
        }

        int startIndex = 0;
        if (selectedFilePath != null) {
            for (int i = 0; i < songs.size(); i++) {
                if (songs.get(i).getPath().equals(selectedFilePath)) {
                    startIndex = i;
                    break;
                }
            }
        }

        if (serviceBound) {
            musicService.setPlaylist(songs, startIndex);
            musicService.updateNotification();
        }
    }

    private Song loadSongMetadata(String path) {
        String title = null, artist = null;
        long duration = 0;
        Uri uri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
        String[] projection = {
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.DURATION
        };
        String selection = MediaStore.Audio.Media.DATA + "=?";
        String[] args = {path};
        try (Cursor c = getContentResolver().query(uri, projection, selection, args, null)) {
            if (c != null && c.moveToFirst()) {
                title = c.getString(0);
                artist = c.getString(1);
                duration = c.getLong(2);
            }
        } catch (Exception ignored) {}

        if (title == null || title.isEmpty()) {
            File f = new File(path);
            String name = f.getName();
            int dot = name.lastIndexOf('.');
            title = dot > 0 ? name.substring(0, dot) : name;
        }
        if (artist == null || artist.isEmpty() || artist.equals("<unknown>")) {
            artist = "Unknown Artist";
        }
        return new Song(title, artist, path, duration);
    }

    private static boolean isAudioFile(File f) {
        String lower = f.getName().toLowerCase();
        for (String ext : new String[]{".mp3", ".flac", ".ogg", ".m4a", ".aac", ".wav", ".opus"}) {
            if (lower.endsWith(ext)) return true;
        }
        return false;
    }

    private void startProgressUpdater() {
        progressUpdater = new Runnable() {
            @Override
            public void run() {
                if (serviceBound && musicService.isPlaying()) {
                    int pos = musicService.getCurrentPosition();
                    int dur = musicService.getDuration();
                    binding.seekBar.setMax(dur > 0 ? dur : 1);
                    binding.seekBar.setProgress(pos);
                    binding.tvCurrentTime.setText(formatTime(pos));
                    binding.tvTotalTime.setText(formatTime(dur));
                }
                handler.postDelayed(this, 500);
            }
        };
        handler.post(progressUpdater);
    }

    private void refreshUI() {
        if (!serviceBound) return;
        Song song = musicService.getCurrentSong();
        boolean playing = musicService.isPlaying();

        binding.tvSongTitle.setText(song != null ? song.getTitle() : "No song loaded");
        binding.tvArtist.setText(song != null ? song.getArtist() : "");
        updatePlayPauseButton(playing);
        updateShuffleButton(musicService.isRandom());

        int dur = musicService.getDuration();
        binding.seekBar.setMax(dur > 0 ? dur : 1);
        binding.seekBar.setProgress(musicService.getCurrentPosition());
        binding.tvTotalTime.setText(formatTime(dur));
        binding.tvCurrentTime.setText(formatTime(musicService.getCurrentPosition()));

        refreshPlaylistUI();
    }

    private void refreshPlaylistUI() {
        if (!serviceBound) return;
        List<Song> pl = musicService.getPlaylist();
        playlistItems.clear();
        playlistItems.addAll(pl);
        playlistAdapter.setCurrentIndex(musicService.getCurrentIndex());
        playlistAdapter.notifyDataSetChanged();
        // Scroll to current
        int idx = musicService.getCurrentIndex();
        if (idx >= 0 && idx < playlistItems.size()) {
            binding.recyclerPlaylist.smoothScrollToPosition(idx);
        }
    }

    private void animateControlButton(ImageButton btn) {
        btn.animate()
                .scaleX(0.80f)
                .scaleY(0.80f)
                .setDuration(70)
                .withEndAction(() -> btn.animate()
                        .scaleX(1.0f)
                        .scaleY(1.0f)
                        .setDuration(70)
                        .start())
                .start();
    }

    private void updatePlayPauseButton(boolean playing) {
        binding.btnPlayPause.setImageResource(playing ? R.drawable.ic_pause : R.drawable.ic_play);
        int onAccent = resolveThemeColor(R.attr.colorOnAccent);
        ImageViewCompat.setImageTintList(binding.btnPlayPause,
                ColorStateList.valueOf(onAccent));
    }

    private void updateShuffleButton(boolean active) {
        binding.btnShuffle.setAlpha(active ? 1.0f : 0.4f);
    }

    private static String formatTime(int ms) {
        long minutes = TimeUnit.MILLISECONDS.toMinutes(ms);
        long seconds = TimeUnit.MILLISECONDS.toSeconds(ms) % 60;
        return String.format(Locale.US, "%d:%02d", minutes, seconds);
    }

    @Override
    protected void onResume() {
        super.onResume();
        IntentFilter filter = new IntentFilter(MusicService.ACTION_STATE_CHANGED);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(stateReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(stateReceiver, filter);
        }
        if (serviceBound) refreshUI();
    }

    @Override
    protected void onPause() {
        super.onPause();
        try { unregisterReceiver(stateReceiver); } catch (Exception ignored) {}
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacksAndMessages(null);
        if (serviceBound) {
            unbindService(serviceConnection);
            serviceBound = false;
        }
    }

    // --- Theme Picker Adapter ---

    interface OnThemeSelectedListener { void onThemeSelected(int index); }

    static class ThemePickerAdapter extends RecyclerView.Adapter<ThemePickerAdapter.ViewHolder> {
        private int selectedIndex;
        private final OnThemeSelectedListener listener;

        ThemePickerAdapter(int selectedIndex, OnThemeSelectedListener listener) {
            this.selectedIndex = selectedIndex;
            this.listener = listener;
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_theme, parent, false);
            return new ViewHolder(v);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            holder.tvName.setText(ThemeManager.THEME_NAMES[position]);

            // Swatch circle
            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(Color.parseColor(ThemeManager.THEME_ACCENT_HEX[position]));
            // Add a thin border for light-accent swatches so they're visible
            circle.setStroke(2, Color.parseColor("#33000000"));
            holder.viewSwatch.setBackground(circle);

            // Show/hide checkmark
            boolean isSelected = position == selectedIndex;
            holder.ivSelected.setVisibility(isSelected ? View.VISIBLE : View.INVISIBLE);

            // Text color: alternate dark/light label
            boolean isLightTheme = !ThemeManager.THEME_IS_DARK[position];
            int textColor = isLightTheme ? Color.parseColor("#1A1A1A") : Color.parseColor("#CCCCCC");
            holder.tvName.setTextColor(textColor);

            holder.itemView.setOnClickListener(v -> {
                selectedIndex = position;
                notifyDataSetChanged();
                listener.onThemeSelected(position);
            });
        }

        @Override
        public int getItemCount() { return ThemeManager.THEME_NAMES.length; }

        static class ViewHolder extends RecyclerView.ViewHolder {
            View viewSwatch;
            TextView tvName;
            ImageView ivSelected;
            ViewHolder(View v) {
                super(v);
                viewSwatch = v.findViewById(R.id.view_swatch);
                tvName = v.findViewById(R.id.tv_theme_name);
                ivSelected = v.findViewById(R.id.iv_selected);
            }
        }
    }

    // --- Playlist Adapter ---

    interface OnSongClickListener { void onSongClicked(int position); }

    static class PlaylistAdapter extends RecyclerView.Adapter<PlaylistAdapter.ViewHolder> {
        private final List<Song> songs;
        private final OnSongClickListener listener;
        private int currentIndex = -1;

        PlaylistAdapter(List<Song> songs, OnSongClickListener listener) {
            this.songs = songs;
            this.listener = listener;
        }

        void setCurrentIndex(int index) { this.currentIndex = index; }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_song, parent, false);
            return new ViewHolder(v);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            Song song = songs.get(position);
            holder.tvTitle.setText(song.getTitle());
            holder.tvArtist.setText(song.getArtist());
            boolean isCurrent = position == currentIndex;
            holder.itemView.setSelected(isCurrent);
            holder.tvTitle.setAlpha(isCurrent ? 1.0f : 0.85f);
            holder.tvIndex.setText(String.valueOf(position + 1));
            holder.itemView.setOnClickListener(v -> listener.onSongClicked(position));
        }

        @Override
        public int getItemCount() { return songs.size(); }

        static class ViewHolder extends RecyclerView.ViewHolder {
            TextView tvTitle, tvArtist, tvIndex;
            ViewHolder(View v) {
                super(v);
                tvTitle = v.findViewById(R.id.tv_song_title);
                tvArtist = v.findViewById(R.id.tv_song_artist);
                tvIndex = v.findViewById(R.id.tv_song_index);
            }
        }
    }
}
