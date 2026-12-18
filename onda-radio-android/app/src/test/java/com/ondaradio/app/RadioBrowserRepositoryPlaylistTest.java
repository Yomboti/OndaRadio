package com.ondaradio.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

public class RadioBrowserRepositoryPlaylistTest {
    @Test public void sortsPlsEntriesByFileNumber() {
        String pls = "[playlist]\nFile2=https://radio.example/two.mp3\n"
                + "File1=https://radio.example/one.mp3\nTitle1=One\nVersion=2";
        List<String> result = RadioBrowserRepository.parsePlaylistText(
                pls, "https://radio.example/list.pls");
        assertEquals(Arrays.asList("https://radio.example/one.mp3",
                "https://radio.example/two.mp3"), result);
    }

    @Test public void resolvesRelativeM3uEntriesAndSkipsComments() {
        String m3u = "#EXTM3U\n#EXTINF:-1,Station One\n../stream/one.mp3\n"
                + "https://cdn.example/two.aac";
        List<String> result = RadioBrowserRepository.parsePlaylistText(
                m3u, "https://radio.example/lists/channels.m3u");
        assertEquals(Arrays.asList("https://radio.example/stream/one.mp3",
                "https://cdn.example/two.aac"), result);
    }

    @Test public void rejectsUnsafeAndMalformedTargets() {
        String m3u = "#EXTM3U\nnot a URL\njavascript:alert(1)\nftp://bad.example/stream\n"
                + "https://radio.example/good.mp3";
        List<String> result = RadioBrowserRepository.parsePlaylistText(
                m3u, "https://radio.example/list.m3u");
        assertEquals(Arrays.asList("https://radio.example/good.mp3"), result);
        assertNull(RadioBrowserRepository.absolutize("javascript:alert(1)",
                "https://radio.example/list.m3u"));
    }
}
