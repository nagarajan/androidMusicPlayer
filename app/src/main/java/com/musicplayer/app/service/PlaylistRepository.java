package com.musicplayer.app.service;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import com.musicplayer.app.model.Song;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Persists the active playlist, current song index, play position, and shuffle
 * state to SharedPreferences as a JSON blob. Uses org.json which is part of
 * the Android platform -- no extra dependency required.
 */
public class PlaylistRepository {

    private static final String TAG = "PlaylistRepository";
    private static final String PREFS = "playlist_prefs";
    private static final String KEY_PLAYLIST = "playlist_json";
    private static final String KEY_INDEX = "current_index";
    private static final String KEY_POSITION = "play_position_ms";
    private static final String KEY_RANDOM = "is_random";

    private final SharedPreferences prefs;

    public PlaylistRepository(Context context) {
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // -----------------------------------------------------------------------
    // Save
    // -----------------------------------------------------------------------

    public void save(List<Song> playlist, int currentIndex, int positionMs, boolean isRandom) {
        try {
            JSONArray array = new JSONArray();
            for (Song song : playlist) {
                JSONObject obj = new JSONObject();
                obj.put("path", song.getPath());
                obj.put("title", song.getTitle());
                obj.put("artist", song.getArtist());
                obj.put("duration", song.getDuration());
                array.put(obj);
            }
            prefs.edit()
                    .putString(KEY_PLAYLIST, array.toString())
                    .putInt(KEY_INDEX, currentIndex)
                    .putInt(KEY_POSITION, positionMs)
                    .putBoolean(KEY_RANDOM, isRandom)
                    .apply();
        } catch (Exception e) {
            Log.e(TAG, "Failed to save playlist", e);
        }
    }

    public void savePosition(int positionMs) {
        prefs.edit().putInt(KEY_POSITION, positionMs).apply();
    }

    // -----------------------------------------------------------------------
    // Load
    // -----------------------------------------------------------------------

    public List<Song> loadPlaylist() {
        List<Song> result = new ArrayList<>();
        String json = prefs.getString(KEY_PLAYLIST, null);
        if (json == null) return result;
        try {
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                JSONObject obj = array.getJSONObject(i);
                String path = obj.getString("path");
                String title = obj.optString("title", "");
                String artist = obj.optString("artist", "Unknown Artist");
                long duration = obj.optLong("duration", 0);
                // Skip files that no longer exist on disk
                if (new java.io.File(path).exists()) {
                    result.add(new Song(title, artist, path, duration));
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to load playlist", e);
        }
        return result;
    }

    public int loadCurrentIndex() {
        return prefs.getInt(KEY_INDEX, 0);
    }

    public int loadPositionMs() {
        return prefs.getInt(KEY_POSITION, 0);
    }

    public boolean loadIsRandom() {
        return prefs.getBoolean(KEY_RANDOM, false);
    }

    public boolean hasPlaylist() {
        return prefs.contains(KEY_PLAYLIST);
    }
}
