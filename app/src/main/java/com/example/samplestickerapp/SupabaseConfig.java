package com.example.samplestickerapp;

/**
 * Configuration for Supabase PostgreSQL database connection.
 * Replace the placeholder SUPABASE_URL and SUPABASE_ANON_KEY with your
 * project's credentials from the Supabase Project Dashboard -> Settings -> API.
 */
public final class SupabaseConfig {

    private SupabaseConfig() {
    }

    /**
     * Your Supabase project URL (e.g., "https://xyzcompany.supabase.co").
     */
    public static final String SUPABASE_URL = "SUPABASE_URL";

    /**
     * Your Supabase anon (public) key.
     */
    public static final String SUPABASE_ANON_KEY = "SUPABASE_ANON_KEY";

    /**
     * Table name in Supabase storing the sticker packs.
     */
    public static final String TABLE_STICKER_PACKS = "sticker_packs";

    /**
     * Default number of sticker packs to fetch per page when scrolling.
     */
    public static final int PAGE_SIZE = 6;

    /**
     * Check if valid Supabase credentials have been configured.
     */
    public static boolean isConfigured() {
        return SUPABASE_URL != null
                && !SUPABASE_URL.isEmpty()
                && !SUPABASE_URL.contains("YOUR_PROJECT_ID")
                && SUPABASE_ANON_KEY != null
                && !SUPABASE_ANON_KEY.isEmpty()
                && !SUPABASE_ANON_KEY.equals("YOUR_SUPABASE_ANON_KEY");
    }
}
