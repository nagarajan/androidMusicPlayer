package com.musicplayer.app.ui;

import android.content.Intent;
import android.os.Bundle;
import android.os.Environment;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.DividerItemDecoration;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.musicplayer.app.R;
import com.musicplayer.app.databinding.ActivityFileBrowserBinding;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

public class FileBrowserActivity extends AppCompatActivity {

    public static final String EXTRA_SELECTED_FILE = "selected_file";
    public static final String EXTRA_SELECTED_FOLDER = "selected_folder";
    private static final String[] AUDIO_EXTENSIONS = {".mp3", ".flac", ".ogg", ".m4a", ".aac", ".wav", ".opus"};

    private ActivityFileBrowserBinding binding;
    private FileAdapter adapter;
    private File currentDir;
    private final List<FileItem> items = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.applyTheme(this);
        super.onCreate(savedInstanceState);
        binding = ActivityFileBrowserBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        setSupportActionBar(binding.toolbar);
        ActionBar ab = getSupportActionBar();
        if (ab != null) {
            ab.setDisplayHomeAsUpEnabled(true);
            ab.setTitle("Browse Files");
        }

        adapter = new FileAdapter(items, this::onItemClicked);
        binding.recyclerView.setLayoutManager(new LinearLayoutManager(this));
        binding.recyclerView.addItemDecoration(new DividerItemDecoration(this, DividerItemDecoration.VERTICAL));
        binding.recyclerView.setAdapter(adapter);

        // Apply accent color to the play folder button
        android.util.TypedValue tv = new android.util.TypedValue();
        getTheme().resolveAttribute(R.attr.colorAccentMain, tv, true);
        int accent = tv.data;
        getTheme().resolveAttribute(R.attr.colorOnAccent, tv, true);
        int onAccent = tv.data;
        binding.btnPlayFolder.setBackgroundTintList(
                android.content.res.ColorStateList.valueOf(accent));
        binding.btnPlayFolder.setTextColor(onAccent);

        currentDir = Environment.getExternalStorageDirectory();
        navigateTo(currentDir);
    }

    private void navigateTo(File dir) {
        currentDir = dir;
        binding.tvCurrentPath.setText(dir.getAbsolutePath());
        items.clear();

        File[] files = dir.listFiles();
        if (files != null) {
            List<File> fileList = new ArrayList<>(Arrays.asList(files));
            fileList.sort(Comparator.comparing(f -> f.getName().toLowerCase()));

            // Directories first
            for (File f : fileList) {
                if (f.isDirectory() && !f.isHidden()) {
                    items.add(new FileItem(f, FileItem.TYPE_DIRECTORY));
                }
            }
            // Then audio files
            boolean hasAudio = false;
            for (File f : fileList) {
                if (f.isFile() && isAudioFile(f)) {
                    items.add(new FileItem(f, FileItem.TYPE_AUDIO));
                    hasAudio = true;
                }
            }

            if (hasAudio) {
                binding.btnPlayFolder.setVisibility(View.VISIBLE);
                binding.btnPlayFolder.setOnClickListener(v -> {
                    Intent result = new Intent();
                    result.putExtra(EXTRA_SELECTED_FOLDER, dir.getAbsolutePath());
                    setResult(RESULT_OK, result);
                    finish();
                });
            } else {
                binding.btnPlayFolder.setVisibility(View.GONE);
            }
        }

        adapter.notifyDataSetChanged();
    }

    private void onItemClicked(FileItem item) {
        if (item.type == FileItem.TYPE_DIRECTORY) {
            navigateTo(item.file);
        } else {
            Intent result = new Intent();
            result.putExtra(EXTRA_SELECTED_FILE, item.file.getAbsolutePath());
            result.putExtra(EXTRA_SELECTED_FOLDER, item.file.getParent());
            setResult(RESULT_OK, result);
            finish();
        }
    }

    private static boolean isAudioFile(File f) {
        String lower = f.getName().toLowerCase();
        for (String ext : AUDIO_EXTENSIONS) {
            if (lower.endsWith(ext)) return true;
        }
        return false;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            File parent = currentDir.getParentFile();
            if (parent != null && !currentDir.equals(Environment.getExternalStorageDirectory())) {
                navigateTo(parent);
            } else {
                finish();
            }
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    public void onBackPressed() {
        File parent = currentDir.getParentFile();
        if (parent != null && !currentDir.equals(Environment.getExternalStorageDirectory())) {
            navigateTo(parent);
        } else {
            super.onBackPressed();
        }
    }

    // --- Data model ---

    static class FileItem {
        static final int TYPE_DIRECTORY = 0;
        static final int TYPE_AUDIO = 1;
        final File file;
        final int type;

        FileItem(File file, int type) {
            this.file = file;
            this.type = type;
        }
    }

    // --- Adapter ---

    interface OnItemClickListener {
        void onItemClicked(FileItem item);
    }

    static class FileAdapter extends RecyclerView.Adapter<FileAdapter.ViewHolder> {
        private final List<FileItem> items;
        private final OnItemClickListener listener;

        FileAdapter(List<FileItem> items, OnItemClickListener listener) {
            this.items = items;
            this.listener = listener;
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_file, parent, false);
            return new ViewHolder(v);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            FileItem item = items.get(position);
            holder.tvName.setText(item.file.getName());
            holder.tvType.setText(item.type == FileItem.TYPE_DIRECTORY ? "Folder" : "Audio");
            holder.itemView.setOnClickListener(v -> listener.onItemClicked(item));
        }

        @Override
        public int getItemCount() { return items.size(); }

        static class ViewHolder extends RecyclerView.ViewHolder {
            TextView tvName, tvType;
            ViewHolder(View v) {
                super(v);
                tvName = v.findViewById(R.id.tv_file_name);
                tvType = v.findViewById(R.id.tv_file_type);
            }
        }
    }
}
