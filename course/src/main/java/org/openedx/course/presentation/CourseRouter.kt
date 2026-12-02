package org.openedx.course.presentation

import androidx.fragment.app.FragmentManager
import org.openedx.course.presentation.handouts.HandoutsType
import org.openedx.course.presentation.unit.container.CourseViewMode

interface CourseRouter {

    fun navigateToNoAccess(
        fm: FragmentManager,
        title: String
    )

    fun navigateToCourseSubsections(
        fm: FragmentManager,
        courseId: String,
        subSectionId: String,
        unitId: String = "",
        componentId: String = "",
        mode: CourseViewMode
    )

    fun navigateToCourseContainer(
        fm: FragmentManager,
        courseId: String,
        unitId: String,
        componentId: String = "",
        mode: CourseViewMode
    )

    fun replaceCourseContainer(
        fm: FragmentManager,
        courseId: String,
        unitId: String,
        componentId: String = "",
        mode: CourseViewMode
    )

    fun navigateToFullScreenVideo(
        fm: FragmentManager,
        videoUrl: String,
        videoTime: Long,
        blockId: String,
        courseId: String,
        isPlaying: Boolean,
        startTimeMs: Long = 0L,
        endTimeMs: Long = 0L
    )

    fun navigateToFullScreenYoutubeVideo(
        fm: FragmentManager,
        videoUrl: String,
        videoTime: Long,
        blockId: String,
        courseId: String,
        isPlaying: Boolean
    )

    fun navigateToHandoutsWebView(
        fm: FragmentManager,
        courseId: String,
        type: HandoutsType
    )

    fun navigateToCourseDetail(fm: FragmentManager, courseId: String)

    fun navigateToDownloadQueue(fm: FragmentManager, descendants: List<String> = arrayListOf())

    fun navigateToDiscover(fm: FragmentManager)

    fun navigateToWebContent(fm: FragmentManager, title: String, url: String, shareText: String)

    fun navigateToCourseNotifications(fm: FragmentManager, courseId: String, courseTitle: String)

    fun navigateToCourseRegistration(fm: FragmentManager, courseId: String, formId: String)
}
