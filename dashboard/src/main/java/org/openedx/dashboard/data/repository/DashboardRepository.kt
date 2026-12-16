package org.openedx.dashboard.data.repository

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import org.openedx.core.AppUpdateState
import org.openedx.core.data.api.CourseApi
import org.openedx.core.data.model.room.WishlistEntity
import org.openedx.core.data.model.room.discovery.CourseSharingUtmParametersDb
import org.openedx.core.data.model.room.discovery.EnrolledCourseDataDb
import org.openedx.core.data.model.room.discovery.EnrolledCourseEntity
import org.openedx.core.data.model.room.discovery.ProgressDb
import org.openedx.core.data.storage.CorePreferences
import org.openedx.core.domain.model.CourseEnrollments
import org.openedx.core.domain.model.DashboardCourseList
import org.openedx.core.domain.model.EnrolledCourse
import org.openedx.core.module.db.DownloadDao
import org.openedx.core.system.notifier.app.AppNotifier
import org.openedx.core.system.notifier.app.AppUpgradeEvent
import org.openedx.dashboard.data.DashboardDao
import org.openedx.dashboard.data.api.DashboardApi
import org.openedx.dashboard.data.model.AchievementDto
import org.openedx.dashboard.data.model.AchievementsAllDto
import org.openedx.dashboard.data.model.AppVersionRequest
import org.openedx.dashboard.data.model.AppVersionResponse
import org.openedx.dashboard.data.model.CourseItemDto
import org.openedx.dashboard.data.model.NotificationRequest
import org.openedx.dashboard.data.model.NotificationResponse
import org.openedx.dashboard.data.model.PaginatedDto
import org.openedx.dashboard.data.model.RecommendationDto
import org.openedx.dashboard.data.model.SummaryCardDto
import org.openedx.dashboard.data.model.WishlistItemData
import org.openedx.dashboard.data.model.WishlistRequest
import org.openedx.dashboard.data.model.WishlistResponse
import org.openedx.dashboard.domain.CourseStatusFilter
import org.openedx.foundation.utils.FileUtil
import java.util.Locale

class DashboardRepository(
    private val api: CourseApi,
    private val dashboardApi: DashboardApi,
    private val dao: DashboardDao,
    private val preferencesManager: CorePreferences,
    private val fileUtil: FileUtil,
    private val wishlistApi: org.openedx.dashboard.data.api.WishlistApi,
    private val downloadDao: DownloadDao? = null,
    private val context: Context? = null,
    private val appNotifier: AppNotifier? = null,
) {

    suspend fun getEnrolledCourses(page: Int): DashboardCourseList {
        val user = preferencesManager.user
        val result = api.getEnrolledCourses(
            username = user?.username ?: "",
            page = page
        )
        preferencesManager.appConfig = result.configs.mapToDomain()

        if (page == 1) dao.clearCachedData()
        dao.insertEnrolledCourseEntity(
            *result.enrollments.results.map { it.mapToRoomEntity() }
                .toTypedArray()
        )
        return result.enrollments.mapToDomain()
    }

    suspend fun getEnrolledCoursesFromCache(): List<EnrolledCourse> {
        val list = dao.readAllData()
        val cachedEnrolled = list.map { it.mapToDomain() }
        if (cachedEnrolled.isNotEmpty() || downloadDao == null) {
            return cachedEnrolled
        }
        var downloadedPreviews = downloadDao.getDownloadCoursesPreview()
        if (downloadedPreviews.isEmpty()) {
            val downloadModels = downloadDao.readAllData().map { it.mapToDomain() }
            if (downloadModels.isNotEmpty()) {
                val coursesMap = downloadModels.groupBy { it.courseId }
                downloadedPreviews = coursesMap.map { (courseId, models) ->
                    org.openedx.core.data.model.room.DownloadCoursePreview(
                        id = courseId,
                        name = models.firstOrNull()?.title ?: courseId,
                        image = "",
                        totalSize = models.sumOf { it.size }
                    )
                }
            }
        }
        if (downloadedPreviews.isNotEmpty()) {
            return downloadedPreviews.map { preview ->
                EnrolledCourseEntity(
                    courseId = preview.id,
                    auditAccessExpires = "",
                    created = "",
                    mode = "",
                    isActive = true,
                    course = EnrolledCourseDataDb(
                        id = preview.id,
                        name = preview.name ?: preview.id,
                        number = "",
                        org = "",
                        start = "",
                        startDisplay = "",
                        startType = "",
                        end = "",
                        dynamicUpgradeDeadline = "",
                        subscriptionId = "",
                        coursewareAccess = null,
                        media = null,
                        courseImage = preview.image ?: "",
                        courseAbout = "",
                        courseSharingUtmParameters = CourseSharingUtmParametersDb("", ""),
                        courseUpdates = "",
                        courseHandouts = "",
                        discussionUrl = "",
                        videoOutline = "",
                        isSelfPaced = false
                    ),
                    certificate = null,
                    progress = ProgressDb.DEFAULT_PROGRESS,
                    courseStatus = null,
                    courseAssignments = null
                ).mapToDomain()
            }
        }
        return emptyList()
    }

    suspend fun getMainUserCourses(pageSize: Int): CourseEnrollments {
        val result = api.getUserCourses(
            username = preferencesManager.user?.username ?: "",
            pageSize = pageSize
        )
        preferencesManager.appConfig = result.configs.mapToDomain()

        fileUtil.saveObjectToFile(result)
        return result.mapToDomain()
    }

    suspend fun getAllUserCourses(page: Int, status: CourseStatusFilter?): DashboardCourseList {
        val user = preferencesManager.user
        val result = api.getUserCourses(
            username = user?.username ?: "",
            page = page,
            status = status?.key,
            fields = listOf("course_progress")
        )
        preferencesManager.appConfig = result.configs.mapToDomain()

        dao.clearCachedData()
        dao.insertEnrolledCourseEntity(
            *result.enrollments.results
                .map { it.mapToRoomEntity() }
                .toTypedArray()
        )
        return result.enrollments.mapToDomain()
    }

    suspend fun getSummaryCards(): List<SummaryCardDto> {
        return dashboardApi.getSummaryCards()
    }

    suspend fun getContinueLearning(): List<CourseItemDto> {
        return dashboardApi.getContinueLearning()
    }

    suspend fun getAchievements(): List<AchievementDto> {
        return dashboardApi.getAchievements()
    }

    suspend fun getRecommended(): List<RecommendationDto> {
        return dashboardApi.getRecommendedCourses()
    }

    suspend fun getWishlist(): PaginatedDto<WishlistItemData> {
        val response = dashboardApi.getWishlist()
        dao.clearWishlist()
        val entities = response.results.map {
            WishlistEntity(
                id = it.id ?: "",
                title = it.title ?: "",
                description = it.description ?: "",
                image = (it.image ?: "").replace("`", "").trim(),
                duration = it.duration ?: "",
                progress = it.progress ?: "0",
                category = it.category ?: "",
                level = it.level ?: "",
                rating = it.rating?.toString() ?: "",
                reviews = it.reviews?.toString() ?: "",
                instructor = it.instructor ?: ""
            )
        }
        dao.insertWishlistItems(*entities.toTypedArray())
        return response
    }

    suspend fun getInProgress(): PaginatedDto<CourseItemDto> {
        return dashboardApi.getInProgress()
    }

    suspend fun getCompleted(): PaginatedDto<CourseItemDto> {
        return dashboardApi.getCompleted()
    }

    suspend fun getAllAchievements(): AchievementsAllDto {
        return dashboardApi.getAllAchievements()
    }

    suspend fun removeFromWishlist(courseId: String): WishlistResponse {
        return wishlistApi.remove(WishlistRequest(courseId))
    }

    suspend fun addToWishlist(courseId: String): WishlistResponse {
        return wishlistApi.add(WishlistRequest(courseId))
    }

    suspend fun getNotifications(checkedoutnewNotification: Boolean): NotificationResponse {
        return dashboardApi.getNotifications(NotificationRequest(checkedoutnewNotification))
    }

    suspend fun updateAppVersion(): AppVersionResponse? {
        if (preferencesManager.user == null) return null
        val ctx = context ?: return null
        try {
            val request = getAppVersionRequest(ctx)
            val response = dashboardApi.updateAppVersion(request)

            val appVersion = request.appVersion
            val isVersionLess = !response.minimumSupportedVersion.isNullOrBlank() &&
                    isVersionLess(appVersion, response.minimumSupportedVersion)

            val isRequired = response.updateRequired == true || isVersionLess

            if (isRequired) {
                AppUpdateState.lastAppUpgradeEvent = AppUpgradeEvent.UpgradeRequiredEvent
                appNotifier?.send(AppUpgradeEvent.UpgradeRequiredEvent)
            } else if (response.updateAvailable == true && !response.latestVersion.isNullOrBlank()) {
                val event = AppUpgradeEvent.UpgradeRecommendedEvent(response.latestVersion)
                AppUpdateState.lastAppUpgradeEvent = event
                appNotifier?.send(event)
            }
            return response
        } catch (e: Exception) {
            e.printStackTrace()
            return null
        }
    }

    private fun getAppVersionRequest(context: Context): AppVersionRequest {
        val packageInfo = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
        } catch (e: Exception) {
            null
        }

        val appVersion = packageInfo?.versionName ?: "1.0.0"
        val versionCode = if (packageInfo != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                packageInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                packageInfo.versionCode.toLong()
            }
        } else {
            0L
        }

        val manufacturer = Build.MANUFACTURER.orEmpty()
        val model = Build.MODEL.orEmpty()
        val deviceName = if (model.lowercase().startsWith(manufacturer.lowercase())) {
            model.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
        } else {
            "${manufacturer.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }} $model".trim()
        }

        val osVersion = "Android ${Build.VERSION.RELEASE}"

        val androidId = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        val deviceId = if (!androidId.isNullOrBlank()) androidId else "android-${Build.BOARD}-${Build.MODEL}"

        val displayMetrics = context.resources.displayMetrics
        val additionalInfo = mapOf<String, Any?>(
            "sdk_version" to Build.VERSION.SDK_INT,
            "package_name" to context.packageName,
            "version_code" to versionCode,
            "device_brand" to Build.BRAND,
            "device_product" to Build.PRODUCT,
            "device_hardware" to Build.HARDWARE,
            "locale" to Locale.getDefault().toString(),
            "time_zone" to java.util.TimeZone.getDefault().id,
            "display_density_dpi" to displayMetrics.densityDpi,
            "screen_width_px" to displayMetrics.widthPixels,
            "screen_height_px" to displayMetrics.heightPixels
        )

        return AppVersionRequest(
            appVersion = appVersion,
            deviceName = deviceName,
            osVersion = osVersion,
            deviceId = deviceId,
            platform = "android",
            additionalInfo = additionalInfo
        )
    }

    private fun isVersionLess(currentVersion: String, minVersion: String): Boolean {
        try {
            val currentParts = currentVersion.split(".").mapNotNull { it.takeWhile { char -> char.isDigit() }.toIntOrNull() }
            val minParts = minVersion.split(".").mapNotNull { it.takeWhile { char -> char.isDigit() }.toIntOrNull() }
            val maxLen = maxOf(currentParts.size, minParts.size)
            for (i in 0 until maxLen) {
                val c = currentParts.getOrElse(i) { 0 }
                val m = minParts.getOrElse(i) { 0 }
                if (c < m) return true
                if (c > m) return false
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return false
    }
}
