package com.mediguard.app

import com.mediguard.app.ui.nearby.HealthcareCategory
import com.mediguard.app.ui.nearby.NearbyMapsLauncher
import com.mediguard.app.util.UserLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NearbyHealthcareMapsTest {

    @Test
    fun testHealthcareCategoryDefinitions() {
        assertEquals("Hospitals", HealthcareCategory.HOSPITALS.title)
        assertEquals("Find nearby hospitals.", HealthcareCategory.HOSPITALS.subtitle)
        assertEquals("hospitals near me", HealthcareCategory.HOSPITALS.query)

        assertEquals("Clinics", HealthcareCategory.CLINICS.title)
        assertEquals("Find nearby medical clinics.", HealthcareCategory.CLINICS.subtitle)
        assertEquals("clinics near me", HealthcareCategory.CLINICS.query)

        assertEquals("Pharmacies", HealthcareCategory.PHARMACIES.title)
        assertEquals("Find nearby medical stores.", HealthcareCategory.PHARMACIES.subtitle)
        assertEquals("pharmacies near me", HealthcareCategory.PHARMACIES.query)
    }

    @Test
    fun testGeoUriStringWithCoordinates() {
        val lat = 13.0827
        val lng = 80.2707

        val hospitalUri = HealthcareCategory.HOSPITALS.buildGeoUriString(lat, lng)
        assertTrue("Hospital URI should start with geo coordinates", hospitalUri.startsWith("geo:13.0827,80.2707?q="))
        assertTrue("Hospital URI should contain query", hospitalUri.contains("hospitals"))

        val clinicUri = HealthcareCategory.CLINICS.buildGeoUriString(lat, lng)
        assertTrue("Clinic URI should start with geo coordinates", clinicUri.startsWith("geo:13.0827,80.2707?q="))
        assertTrue("Clinic URI should contain query", clinicUri.contains("clinics"))

        val pharmacyUri = HealthcareCategory.PHARMACIES.buildGeoUriString(lat, lng)
        assertTrue("Pharmacy URI should start with geo coordinates", pharmacyUri.startsWith("geo:13.0827,80.2707?q="))
        assertTrue("Pharmacy URI should contain query", pharmacyUri.contains("pharmacies"))
    }

    @Test
    fun testGeoUriStringWithoutCoordinates() {
        val hospitalUri = HealthcareCategory.HOSPITALS.buildGeoUriString(null, null)
        assertEquals("geo:0,0?q=hospitals+near+me", hospitalUri)

        val clinicUri = HealthcareCategory.CLINICS.buildGeoUriString(null, null)
        assertEquals("geo:0,0?q=clinics+near+me", clinicUri)

        val pharmacyUri = HealthcareCategory.PHARMACIES.buildGeoUriString(null, null)
        assertEquals("geo:0,0?q=pharmacies+near+me", pharmacyUri)
    }

    @Test
    fun testWebSearchUrls() {
        val hospitalUrl = HealthcareCategory.HOSPITALS.buildWebSearchUrl()
        assertEquals(
            "https://www.google.com/maps/search/?api=1&query=hospitals+near+me&query_place_id=",
            hospitalUrl
        )

        val clinicUrl = HealthcareCategory.CLINICS.buildWebSearchUrl()
        assertEquals(
            "https://www.google.com/maps/search/?api=1&query=clinics+near+me&query_place_id=",
            clinicUrl
        )

        val pharmacyUrl = HealthcareCategory.PHARMACIES.buildWebSearchUrl()
        assertEquals(
            "https://www.google.com/maps/search/?api=1&query=pharmacies+near+me&query_place_id=",
            pharmacyUrl
        )
    }

    @Test
    fun testUserLocationModel() {
        val location = UserLocation(
            latitude = 12.9716,
            longitude = 77.5946,
            accuracy = 15.0f
        )
        assertEquals(12.9716, location.latitude, 0.0001)
        assertEquals(77.5946, location.longitude, 0.0001)
        assertNotNull(location.accuracy)
        assertEquals(15.0f, location.accuracy!!, 0.01f)
    }

    @Test
    fun testGoogleMapsTargetPackage() {
        assertEquals("com.google.android.apps.maps", NearbyMapsLauncher.GOOGLE_MAPS_PACKAGE)
    }

    @Test
    fun testCategoryIconsNotNull() {
        assertTrue(HealthcareCategory.HOSPITALS.iconRes != 0)
        assertTrue(HealthcareCategory.CLINICS.iconRes != 0)
        assertTrue(HealthcareCategory.PHARMACIES.iconRes != 0)
    }
}
