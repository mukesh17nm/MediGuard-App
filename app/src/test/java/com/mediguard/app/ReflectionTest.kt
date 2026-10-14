package com.mediguard.app

import io.github.jan.supabase.gotrue.OtpType
import org.junit.Test

class ReflectionTest {
    @Test
    fun testOtpType() {
        val clazz = io.github.jan.supabase.gotrue.OtpType.Email::class.java
        println("Is enum: ${clazz.isEnum}")
        println("Is interface: ${clazz.isInterface}")
        println("Declared classes:")
        clazz.declaredClasses.forEach { println(" - ${it.name}") }
        println("Declared fields:")
        clazz.declaredFields.forEach { println(" - ${it.name} type=${it.type}") }
    }
}
