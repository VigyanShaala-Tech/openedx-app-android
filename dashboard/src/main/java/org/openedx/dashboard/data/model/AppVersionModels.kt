package org.openedx.dashboard.data.model

import androidx.annotation.Keep
import com.google.gson.annotations.SerializedName

@Keep
data class AppVersionRequest(
    @SerializedName("app_version")
    val appVersion: String,
    @SerializedName("device_name")
    val deviceName: String,
    @SerializedName("os_version")
    val osVersion: String,
    @SerializedName("device_id")
    val deviceId: String,
    @SerializedName("platform")
    val platform: String = "android",
    @SerializedName("additional_info")
    val additionalInfo: Map<String, Any?> = emptyMap()
)

@Keep
data class AppVersionResponse(
    @SerializedName("success")
    val success: Boolean? = null,
    @SerializedName("message")
    val message: String? = null,
    @SerializedName("email")
    val email: String? = null,
    @SerializedName("app_version")
    val appVersion: String? = null,
    @SerializedName("device_name")
    val deviceName: String? = null,
    @SerializedName("device_id")
    val deviceId: String? = null,
    @SerializedName("os_version")
    val osVersion: String? = null,
    @SerializedName("platform")
    val platform: String? = null,
    @SerializedName("minimum_supported_version")
    val minimumSupportedVersion: String? = null,
    @SerializedName("latest_version")
    val latestVersion: String? = null,
    @SerializedName("update_required")
    val updateRequired: Boolean? = null,
    @SerializedName("update_available")
    val updateAvailable: Boolean? = null
)
