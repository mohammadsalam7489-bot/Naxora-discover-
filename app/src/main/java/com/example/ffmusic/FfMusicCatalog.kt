package com.example.ffmusic

/**
 * Dedicated 50-song candidate catalog exclusively for FF Music Mode.
 * Never mixed with Naxora's regular music library.
 *
 * Licensing Notice:
 * These 50 entries represent an initial candidate tracklist. Recordings, metadata,
 * and streaming rights must be verified before commercial distribution.
 * Tracks are linked only via properly licensed HTTPS streaming manifests or user-imported
 * local audio files (Android Storage Access Framework). No YouTube downloading or extraction is used.
 */
object FfMusicCatalog {

    val candidateTracks: List<FfMusicTrack> = listOf(
        // Category A – Brazilian Phonk / Funk (1–10)
        FfMusicTrack("ff_01", 1, "NO BATIDÃO", "ZXKAI, slxughter", FfMusicCategory.BRAZILIAN_PHONK),
        FfMusicTrack("ff_02", 2, "MONTAGEM TOMADA", "", FfMusicCategory.BRAZILIAN_PHONK),
        FfMusicTrack("ff_03", 3, "PASSO BEM SOLTO", "ATLXS", FfMusicCategory.BRAZILIAN_PHONK),
        FfMusicTrack("ff_04", 4, "MONTAGEM XONADA", "MXZI", FfMusicCategory.BRAZILIAN_PHONK),
        FfMusicTrack("ff_05", 5, "MONTAGEM ALUCINANTE", "DJ ORBITAL", FfMusicCategory.BRAZILIAN_PHONK),
        FfMusicTrack("ff_06", 6, "FUNK UNIVERSO", "", FfMusicCategory.BRAZILIAN_PHONK),
        FfMusicTrack("ff_07", 7, "MONTAGEM LADRAO", "", FfMusicCategory.BRAZILIAN_PHONK),
        FfMusicTrack("ff_08", 8, "MATUSHKA FUNK", "SHADXWLXRD", FfMusicCategory.BRAZILIAN_PHONK),
        FfMusicTrack("ff_09", 9, "OIIAOIIA FUNK", "Yakioto", FfMusicCategory.BRAZILIAN_PHONK),
        FfMusicTrack("ff_10", 10, "FUNK DO BOUNCE", "Ariis", FfMusicCategory.BRAZILIAN_PHONK),

        // Category B – Aggressive / Hard Phonk (11–20)
        FfMusicTrack("ff_11", 11, "FAVHELLA", "ANGELPLAYA", FfMusicCategory.AGGRESSIVE_PHONK),
        FfMusicTrack("ff_12", 12, "EXECUTIONER", "DJ FKU", FfMusicCategory.AGGRESSIVE_PHONK),
        FfMusicTrack("ff_13", 13, "VIDA NOVA", "Emin Nilsen", FfMusicCategory.AGGRESSIVE_PHONK),
        FfMusicTrack("ff_14", 14, "BANDIDO FUNK", "Emin Nilsen", FfMusicCategory.AGGRESSIVE_PHONK),
        FfMusicTrack("ff_15", 15, "KAPOEIRA PHONK", "HXDES", FfMusicCategory.AGGRESSIVE_PHONK),
        FfMusicTrack("ff_16", 16, "LOCK N' LOAD", "HXI", FfMusicCategory.AGGRESSIVE_PHONK),
        FfMusicTrack("ff_17", 17, "MONTAGEM PIXELADA", "", FfMusicCategory.AGGRESSIVE_PHONK),
        FfMusicTrack("ff_18", 18, "MONTAGEM FRAGMENTADA", "", FfMusicCategory.AGGRESSIVE_PHONK),
        FfMusicTrack("ff_19", 19, "FUNK DO BURIED", "MXZI", FfMusicCategory.AGGRESSIVE_PHONK),
        FfMusicTrack("ff_20", 20, "FUNK DO EYAH", "MXZI", FfMusicCategory.AGGRESSIVE_PHONK),

        // Category C – DJ / Slowed / Remix (21–30)
        FfMusicTrack("ff_21", 21, "AVANGARD – Slowed", "", FfMusicCategory.DJ_SLOWED_REMIX),
        FfMusicTrack("ff_22", 22, "FUNK DE BELEZA – Slowed", "", FfMusicCategory.DJ_SLOWED_REMIX),
        FfMusicTrack("ff_23", 23, "ODNOGO ULTRAFUNK", "", FfMusicCategory.DJ_SLOWED_REMIX),
        FfMusicTrack("ff_24", 24, "FUNK DO BALKAN", "", FfMusicCategory.DJ_SLOWED_REMIX),
        FfMusicTrack("ff_25", 25, "MI MAMI FUNK", "", FfMusicCategory.DJ_SLOWED_REMIX),
        FfMusicTrack("ff_26", 26, "SLAVA FUNK!", "", FfMusicCategory.DJ_SLOWED_REMIX),
        FfMusicTrack("ff_27", 27, "LYA FUNK", "", FfMusicCategory.DJ_SLOWED_REMIX),
        FfMusicTrack("ff_28", 28, "2 PHUT HON FUNK", "", FfMusicCategory.DJ_SLOWED_REMIX),
        FfMusicTrack("ff_29", 29, "MONTAGEM PISTOLA", "", FfMusicCategory.DJ_SLOWED_REMIX),
        FfMusicTrack("ff_30", 30, "MONTAGEM UTOPIADA", "", FfMusicCategory.DJ_SLOWED_REMIX),

        // Category D – Gaming Music (31–40)
        FfMusicTrack("ff_31", 31, "FREE FIRE PHONK", "Mashuq Haque", FfMusicCategory.GAMING_MUSIC),
        FfMusicTrack("ff_32", 32, "FREE FIRE Z FUNK", "DJ Viber", FfMusicCategory.GAMING_MUSIC),
        FfMusicTrack("ff_33", 33, "MONTAGEM JOGO", "FORGOTTENAGE", FfMusicCategory.GAMING_MUSIC),
        FfMusicTrack("ff_34", 34, "HIGH FUNK", "DJ Viber", FfMusicCategory.GAMING_MUSIC),
        FfMusicTrack("ff_35", 35, "BATE BATE", "Proof Nation", FfMusicCategory.GAMING_MUSIC),
        FfMusicTrack("ff_36", 36, "ALLEGORY", "Phonk Killer", FfMusicCategory.GAMING_MUSIC),
        FfMusicTrack("ff_37", 37, "MONTAGEM VOLTE", "", FfMusicCategory.GAMING_MUSIC),
        FfMusicTrack("ff_38", 38, "ESPERTA", "INTERWORLD", FfMusicCategory.GAMING_MUSIC),
        FfMusicTrack("ff_39", 39, "NADA MALO", "Eternxlkz", FfMusicCategory.GAMING_MUSIC),
        FfMusicTrack("ff_40", 40, "QUEBRADA", "RXDXVIL", FfMusicCategory.GAMING_MUSIC),

        // Category E – More Gaming Beats (41–50)
        FfMusicTrack("ff_41", 41, "Mortals (Funk Remix)", "LXNGVX, Warriyo", FfMusicCategory.MORE_GAMING_BEATS),
        FfMusicTrack("ff_42", 42, "OFFLINE", "Rameses B", FfMusicCategory.MORE_GAMING_BEATS),
        FfMusicTrack("ff_43", 43, "BUSSIN'", "THIRST", FfMusicCategory.MORE_GAMING_BEATS),
        FfMusicTrack("ff_44", 44, "AIWA", "THIRST", FfMusicCategory.MORE_GAMING_BEATS),
        FfMusicTrack("ff_45", 45, "DANGEROUS", "VOLT VISION", FfMusicCategory.MORE_GAMING_BEATS),
        FfMusicTrack("ff_46", 46, "HIDE YOUR HEART", "VOLT VISION", FfMusicCategory.MORE_GAMING_BEATS),
        FfMusicTrack("ff_47", 47, "COWBELL COMBAT", "Zombr3x", FfMusicCategory.MORE_GAMING_BEATS),
        FfMusicTrack("ff_48", 48, "KNOCKOUT", "Zombr3x", FfMusicCategory.MORE_GAMING_BEATS),
        FfMusicTrack("ff_49", 49, "GOD FREQUENCY", "Zombr3x", FfMusicCategory.MORE_GAMING_BEATS),
        FfMusicTrack("ff_50", 50, "EUPHORIA", "Zombr3x, VXSNRX", FfMusicCategory.MORE_GAMING_BEATS)
    )

    fun resolveLibrary(overrides: Map<String, FfTrackOverride>): List<FfMusicTrack> {
        if (overrides.isEmpty()) return candidateTracks
        return candidateTracks.map { base ->
            val ov = overrides[base.id] ?: return@map base
            base.copy(
                title = ov.title?.takeIf { it.isNotBlank() } ?: base.title,
                artist = ov.artist ?: base.artist,
                albumArtworkUrl = ov.artworkUrl ?: base.albumArtworkUrl,
                licensedStreamUrl = ov.licensedStreamUrl ?: base.licensedStreamUrl,
                localAudioUri = ov.localAudioUri ?: base.localAudioUri,
                isVerified = ov.isVerified || base.isVerified
            )
        }
    }
}
