package com.musicplayer.app.model;

import java.io.File;

public class Song {
    private final String title;
    private final String artist;
    private final String path;
    private final long duration;

    public Song(String path) {
        this.path = path;
        File f = new File(path);
        String name = f.getName();
        // Strip extension
        int dot = name.lastIndexOf('.');
        this.title = dot > 0 ? name.substring(0, dot) : name;
        this.artist = "Unknown Artist";
        this.duration = 0;
    }

    public Song(String title, String artist, String path, long duration) {
        this.title = title;
        this.artist = artist;
        this.path = path;
        this.duration = duration;
    }

    public String getTitle() { return title; }
    public String getArtist() { return artist; }
    public String getPath() { return path; }
    public long getDuration() { return duration; }

    @Override
    public String toString() {
        return title;
    }
}
