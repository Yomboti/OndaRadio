package com.ondaradio.app;

import android.net.Uri;

import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;

/**
 * Entrada común de la biblioteca de OndaRadio.
 *
 * Una entrada puede ser un archivo musical local o una emisora de radio.
 * La UI y la cola trabajan con este modelo; PlaybackService sigue siendo
 * el único propietario del reproductor y de la MediaSession.
 */
public final class PlayableItem {

    public enum SourceType {
        LOCAL_AUDIO,
        RADIO_STATION
    }

    public final String id;
    public final SourceType sourceType;
    public final String title;
    public final String artist;
    public final String album;
    public final String uri;
    public final String artworkUri;
    public final long durationMs;
    public final String mimeType;

    private PlayableItem(
            String id,
            SourceType sourceType,
            String title,
            String artist,
            String album,
            String uri,
            String artworkUri,
            long durationMs,
            String mimeType) {
        this.id = safe(id);
        this.sourceType = sourceType == null ? SourceType.LOCAL_AUDIO : sourceType;
        this.title = safe(title);
        this.artist = safe(artist);
        this.album = safe(album);
        this.uri = safe(uri);
        this.artworkUri = safe(artworkUri);
        this.durationMs = Math.max(0L, durationMs);
        this.mimeType = safe(mimeType);
    }

    public static PlayableItem localAudio(
            long mediaStoreId,
            String title,
            String artist,
            String album,
            String contentUri,
            String artworkUri,
            long durationMs,
            String mimeType) {
        return new PlayableItem(
                "local:" + mediaStoreId,
                SourceType.LOCAL_AUDIO,
                title,
                artist,
                album,
                contentUri,
                artworkUri,
                durationMs,
                mimeType);
    }

    public static PlayableItem radio(Station station) {
        if (station == null) {
            throw new IllegalArgumentException("La emisora no puede ser null");
        }
        String stationId = !safe(station.uuid).isEmpty()
                ? station.uuid
                : station.effectiveUrl();
        return new PlayableItem(
                "radio:" + stationId,
                SourceType.RADIO_STATION,
                station.name,
                "EN VIVO",
                station.country,
                station.effectiveUrl(),
                station.favicon,
                0L,
                "");
    }

    public boolean isRadio() {
        return sourceType == SourceType.RADIO_STATION;
    }

    public boolean isLocalAudio() {
        return sourceType == SourceType.LOCAL_AUDIO;
    }

    /** Convierte ambos tipos al mismo contrato Media3. */
    public MediaItem toMediaItem() {
        MediaMetadata.Builder metadata = new MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setAlbumTitle(album);

        if (!artworkUri.isEmpty()) {
            metadata.setArtworkUri(Uri.parse(artworkUri));
        }

        MediaItem.Builder item = new MediaItem.Builder()
                .setMediaId(id)
                .setUri(uri)
                .setMediaMetadata(metadata.build());

        if (!mimeType.isEmpty()) {
            item.setMimeType(mimeType);
        }
        return item.build();
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }
}
