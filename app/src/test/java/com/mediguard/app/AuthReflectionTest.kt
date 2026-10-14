package com.mediguard.app

import io.github.jan.supabase.gotrue.Auth
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.reflect.full.memberFunctions

class AuthReflectionTest {
    @Test
    fun testSignInWith() {
        val authClass = Auth::class
        val hasClearSession = authClass.memberFunctions.any { it.name == "clearSession" }
        val hasSignOut = authClass.memberFunctions.any { it.name == "signOut" }
        assertTrue("Auth must have clearSession", hasClearSession)
        assertTrue("Auth must have signOut", hasSignOut)
    }
}
