package com.mediguard.app.ui.nearby

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.mediguard.app.R
import java.net.URLEncoder

enum class HealthcareCategory(
    val title: String,
    val subtitle: String,
    val query: String,
    val iconRes: Int
) {
    HOSPITALS(
        title = "Hospitals",
        subtitle = "Find nearby hospitals.",
        query = "hospitals near me",
        iconRes = R.drawable.ic_medical_cross
    ),
    CLINICS(
        title = "Clinics",
        subtitle = "Find nearby medical clinics.",
        query = "clinics near me",
        iconRes = R.drawable.ic_stethoscope
    ),
    PHARMACIES(
        title = "Pharmacies",
        subtitle = "Find nearby medical stores.",
        query = "pharmacies near me",
        iconRes = R.drawable.ic_pill_capsule
    );

    fun encodeQuery(value: String): String {
        return try {
            URLEncoder.encode(value, "UTF-8")
        } catch (_: Exception) {
            value.replace(" ", "+")
        }
    }

    fun buildGeoUriString(latitude: Double?, longitude: Double?): String {
        val encoded = encodeQuery(query)
        return if (latitude != null && longitude != null) {
            "geo:$latitude,$longitude?q=$encoded"
        } else {
            "geo:0,0?q=$encoded"
        }
    }

    fun buildWebSearchUrl(): String {
        val encoded = encodeQuery(query)
        return "https://www.google.com/maps/search/?api=1&query=$encoded&query_place_id="
    }

    fun buildGoogleMapsUri(latitude: Double?, longitude: Double?): Uri {
        return Uri.parse(buildGeoUriString(latitude, longitude))
    }
}

object NearbyMapsLauncher {

    const val GOOGLE_MAPS_PACKAGE = "com.google.android.apps.maps"

    fun buildMapsIntent(category: HealthcareCategory, latitude: Double?, longitude: Double?): Intent {
        val geoUri = category.buildGoogleMapsUri(latitude, longitude)
        return Intent(Intent.ACTION_VIEW, geoUri).apply {
            setPackage(GOOGLE_MAPS_PACKAGE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildBrowserIntent(category: HealthcareCategory): Intent {
        val webUrl = category.buildWebSearchUrl()
        return Intent(Intent.ACTION_VIEW, Uri.parse(webUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun launchCategorySearch(
        context: Context,
        category: HealthcareCategory,
        latitude: Double?,
        longitude: Double?
    ): Boolean {
        val mapIntent = buildMapsIntent(category, latitude, longitude)
        val browserIntent = buildBrowserIntent(category)

        return try {
            val packageManager = context.packageManager
            val canOpenMapApp = mapIntent.resolveActivity(packageManager) != null

            if (canOpenMapApp) {
                context.startActivity(mapIntent)
                true
            } else {
                context.startActivity(browserIntent)
                true
            }
        } catch (_: ActivityNotFoundException) {
            try {
                context.startActivity(browserIntent)
                true
            } catch (e: Exception) {
                Toast.makeText(context, "Unable to open maps: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
                false
            }
        } catch (_: Exception) {
            try {
                context.startActivity(browserIntent)
                true
            } catch (_: Exception) {
                Toast.makeText(context, "Unable to launch maps", Toast.LENGTH_SHORT).show()
                false
            }
        }
    }
}
