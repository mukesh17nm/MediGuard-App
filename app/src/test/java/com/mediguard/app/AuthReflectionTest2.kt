package com.mediguard.app

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.gotrue.Auth
import org.junit.Test
import kotlin.reflect.full.memberFunctions
import kotlin.reflect.full.memberExtensionFunctions

class AuthReflectionTest2 {
    @Test
    fun testHandleDeeplinks() {
        val clientClass = SupabaseClient::class
        println("SupabaseClient extension functions:")
        clientClass.memberExtensionFunctions.forEach { func ->
            if (func.name.contains("handle")) {
                println(" - ${func.name}")
            }
        }
        val authClass = Auth::class
        println("Auth functions:")
        authClass.memberFunctions.forEach { func ->
            if (func.name.contains("handle") || func.name.contains("link")) {
                println(" - ${func.name}")
            }
        }
        println("Auth extension functions:")
        authClass.memberExtensionFunctions.forEach { func ->
            if (func.name.contains("handle")) {
                println(" - ${func.name}")
            }
        }
    }
}
