package com.mediguard.app.data.remote

import com.mediguard.app.BuildConfig
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.gotrue.Auth
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.realtime.Realtime
import io.github.jan.supabase.storage.Storage
import io.github.jan.supabase.gotrue.providers.Google
import io.github.jan.supabase.gotrue.auth

object SupabaseService {

    val client: SupabaseClient by lazy {
        val url = BuildConfig.SUPABASE_URL
        val key = BuildConfig.SUPABASE_KEY
        
        require(url.isNotBlank() && url != "placeholder") {
            "Supabase URL is missing. Please add SUPABASE_URL to local.properties."
        }
        require(key.isNotBlank() && key != "placeholder") {
            "Supabase Key is missing. Please add SUPABASE_KEY to local.properties."
        }

        createSupabaseClient(
            supabaseUrl = url,
            supabaseKey = key
        ) {
            install(Postgrest)
            install(Auth) {
                scheme = "mediguard"
                host = "login-callback"
            }
            install(Storage)
            install(Realtime)
        }
    }
}
