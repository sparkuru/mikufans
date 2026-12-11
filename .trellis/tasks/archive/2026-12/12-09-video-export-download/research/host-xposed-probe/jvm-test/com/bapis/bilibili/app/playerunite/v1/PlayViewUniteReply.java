package com.bapis.bilibili.app.playerunite.v1;

import java.util.Arrays;
import java.util.List;

public class PlayViewUniteReply {
    public long aid = 18994029L;
    public long cid = 30988040L;
    public boolean broken;
    public boolean hasPlayArc() { return true; }
    public Arc getPlayArc() { return new Arc(); }
    public boolean hasVodInfo() { return true; }
    public Vod getVodInfo() { return new Vod(); }

    public enum Category { BIZ_TYPE_UGC }
    public final class Arc {
        public long getAid() { return aid; }
        public long getCid() {
            if (broken) throw new IllegalStateException("private-fixture-sentinel");
            return cid;
        }
        public Category getVideoType() { return Category.BIZ_TYPE_UGC; }
        public int getDrmTechTypeValue() { return 0; }
        public boolean getIsPreview() { return false; }
        @Override public String toString() { throw new AssertionError("object disclosure"); }
    }
    public static final class Vod {
        public List<Stream> getStreamListList() {
            return Arrays.asList(new Stream(true), new Stream(true), new Stream(false));
        }
        public List<Object> getDashAudioList() {
            return Arrays.asList(new DashAudio(30216), new DashAudio(30280));
        }
        public int getQuality() { return 80; }
        public int getVideoCodecid() { return 7; }
    }
    public static final class Stream {
        private final boolean dash;
        public Stream(boolean dash) { this.dash = dash; }
        public boolean hasDashVideo() { return dash; }
        public boolean hasSegmentVideo() { return !dash; }
        public String getUrl() { throw new AssertionError("URL access"); }
        public DashVideo getDashVideo() { return new DashVideo(); }
    }
    public static final class DashVideo {
        public long getId() { return 16; }
        public long getCodecid() { return 7; }
        public String getBaseUrl() {
            return "https://upos-sz-mirrorcosov.bilivideo.com/private-fixture-sentinel.m4s?token=secret";
        }
        public List<String> getBackupUrlList() { return List.of("private-fixture-sentinel-backup"); }
    }
    public static final class DashAudio {
        private final long id;
        public DashAudio(long id) { this.id = id; }
        public long getId() { return id; }
        public String getBaseUrl() {
            return "https://upos-sz-mirrorcosov.bilivideo.com/private-fixture-sentinel-audio.m4s";
        }
        public List<String> getBackupUrlList() { return List.of(); }
    }
}
