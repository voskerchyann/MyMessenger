package com.example.mymessenger

import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.realtime.Realtime
import io.github.jan.supabase.storage.Storage

import io.ktor.client.engine.okhttp.OkHttp

object SupabaseClient {

    private const val SUPABASE_URL = "https://bxhhsbzucrueglifppek.supabase.co"
    private const val SUPABASE_KEY = "sb_publishable_9_ovxL8kU4gmc23vaX_KAw_XnAF-P3p"

    val client = createSupabaseClient(
        supabaseUrl = SUPABASE_URL,
        supabaseKey = SUPABASE_KEY
    ) {
        httpEngine = OkHttp.create()
        install(Auth)
        install(Postgrest)
        install(Realtime)
        install(Storage)
    }
}
