package com.ondaradio.app;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Política única de admisión del catálogo: solo música y exclusión religiosa absoluta. */
public final class ContentPolicy {
    private ContentPolicy() {}

    private static final List<String> RELIGIOUS_TERMS = Arrays.asList(
            "religion","religious","religiosa","religioso","religiosas","religiosos",
            "christian","christianity","christian radio","cristiano","cristiana","cristianismo",
            "iglesia","iglesias","church","churches","gospel","evangelio","evangelical","evangelica","evangelico",
            "worship","adoracion","adoration","alabanza","praise","hymn","hymns","himno","himnos",
            "sacred music","musica sacra","liturgical","liturgia","liturgico","liturgica",
            "sermon","sermons","sermones","predica","predicas","predicacion","preaching",
            "prayer","prayers","oracion","oraciones","rezos","pray","bible","biblia","biblical",
            "quran","koran","islam","islamic","muslim","musulman","musulmana","mezquita","mosque",
            "judaism","jewish","judio","judia","judaismo","torah","tora","sinagoga","synagogue",
            "hindu","hinduism","hinduismo","buddhist","buddhism","budista","budismo",
            "sikh","sikhism","sijismo","mormon","mormonism","jehovah","testigos de jehova",
            "adventist","adventista","pentecostal","pentecostes","catholic","catolico","catolica",
            "protestant","protestante","orthodox christian","ortodoxo cristiano","religious music"
    );

    private static final List<String> NON_MUSIC_TERMS = Arrays.asList(
            "talk","talk radio","news","noticias","sport","sports","deportes","podcast","podcasts",
            "comedy","comedia","spoken word","radio talk","debate","debates","interview","interviews",
            "entrevista","entrevistas","current affairs","actualidad","serious talk"
    );

    private static String normalize(String value) {
        if (value == null) return "";
        String decomposed = Normalizer.normalize(value.toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        String withoutMarks = decomposed.replaceAll("\\p{M}+", "");
        return withoutMarks.replaceAll("[^a-z0-9]+", " ").trim().replaceAll("\\s+", " ");
    }

    private static boolean containsTerm(String haystack, List<String> terms) {
        String padded = " " + normalize(haystack) + " ";
        for (String term : terms) {
            String needle = " " + normalize(term) + " ";
            if (padded.contains(needle)) return true;
        }
        return false;
    }

    public static boolean isAllowedMusicStation(String name, String tags, String description, String homepage) {
        String fields = safe(name) + " " + safe(tags) + " " + safe(description) + " " + safe(homepage);
        if (normalize(fields).isEmpty()) return false;
        return !containsTerm(fields, RELIGIOUS_TERMS) && !containsTerm(fields, NON_MUSIC_TERMS);
    }

    private static String safe(String value) { return value == null ? "" : value; }
}
