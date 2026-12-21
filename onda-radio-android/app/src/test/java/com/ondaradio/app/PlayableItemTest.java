package com.ondaradio.app;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PlayableItemTest {

    @Test
    public void localAudioKeepsMetadataAndUsesLocalIdentity() {
        PlayableItem item = PlayableItem.localAudio(
                42L,
                "Canción",
                "Artista",
                "Álbum",
                "content://media/external/audio/media/42",
                "content://media/external/audio/albumart/7",
                185000L,
                "audio/mpeg");

        assertEquals("local:42", item.id);
        assertTrue(item.isLocalAudio());
        assertFalse(item.isRadio());
        assertEquals("Canción", item.title);
        assertEquals("Artista", item.artist);
        assertEquals(185000L, item.durationMs);
    }

    @Test
    public void radioStationBecomesLivePlayableItem() {
        Station station = new Station();
        station.uuid = "station-123";
        station.name = "Radio Ejemplo";
        station.url = "https://radio.example/stream";
        station.country = "Cuba";
        station.favicon = "https://radio.example/logo.png";

        PlayableItem item = PlayableItem.radio(station);

        assertEquals("radio:station-123", item.id);
        assertTrue(item.isRadio());
        assertFalse(item.isLocalAudio());
        assertEquals("Radio Ejemplo", item.title);
        assertEquals("EN VIVO", item.artist);
        assertEquals(station.url, item.uri);
        assertEquals(0L, item.durationMs);
    }

    @Test
    public void nullTextAndNegativeDurationAreNormalized() {
        PlayableItem item = PlayableItem.localAudio(
                9L, null, null, null, null, null, -1L, null);

        assertEquals("", item.title);
        assertEquals("", item.artist);
        assertEquals("", item.uri);
        assertEquals(0L, item.durationMs);
    }
}
