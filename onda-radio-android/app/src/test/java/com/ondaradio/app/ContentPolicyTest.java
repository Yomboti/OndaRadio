package com.ondaradio.app;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ContentPolicyTest {
    @Test public void admitsKnownMusicGenres() {
        assertTrue(ContentPolicy.isAllowedMusicStation("Salsa 98", "salsa, tropical", "", ""));
        assertTrue(ContentPolicy.isAllowedMusicStation("Jazz FM", "jazz", "music", ""));
        assertTrue(ContentPolicy.isAllowedMusicStation("Dance Wave", "electronic dance house", "", ""));
        assertTrue(ContentPolicy.isAllowedMusicStation("Radio", "country", "", ""));
    }

    @Test public void rejectsStationsWithoutMusicEvidence() {
        assertFalse(ContentPolicy.isAllowedMusicStation("Radio Uno", "", "", ""));
        assertFalse(ContentPolicy.isAllowedMusicStation(null, null, null, null));
        assertFalse(ContentPolicy.isAllowedMusicStation("Popular News", "popular", "", ""));
    }

    @Test public void excludesReligiousContentEvenWhenMusicIsAlsoPresent() {
        assertFalse(ContentPolicy.isAllowedMusicStation("Gospel Music", "gospel, pop", "", ""));
        assertFalse(ContentPolicy.isAllowedMusicStation("Salsa Radio", "salsa", "iglesia y adoracion", ""));
        assertFalse(ContentPolicy.isAllowedMusicStation("Radio", "rock", "sunday service", ""));
        assertFalse(ContentPolicy.isAllowedMusicStation("Radio", "music", "sabbath", ""));
        assertFalse(ContentPolicy.isAllowedMusicStation("Radio", "pop", "worship music", ""));
    }

    @Test public void excludesTalkNewsSportsAndPodcasts() {
        assertFalse(ContentPolicy.isAllowedMusicStation("Rock News", "rock", "news", ""));
        assertFalse(ContentPolicy.isAllowedMusicStation("Sports Radio", "sports, music", "", ""));
        assertFalse(ContentPolicy.isAllowedMusicStation("Podcast", "pop", "spoken word", ""));
        assertFalse(ContentPolicy.isAllowedMusicStation("Radio", "jazz", "interviews", ""));
    }

    @Test public void normalizesAccentsAndUsesWholeTerms() {
        assertTrue(ContentPolicy.isAllowedMusicStation("Café Salsa", "música tropical", "", ""));
        assertFalse(ContentPolicy.isAllowedMusicStation("Radio", "popularity", "", ""));
    }

    @Test public void scansAllMetadataFields() {
        assertTrue(ContentPolicy.isAllowedMusicStation("Station", "", "continuous electronic music", ""));
        assertFalse(ContentPolicy.isAllowedMusicStation("Station", "rock", "", "https://church.example"));
    }
}
