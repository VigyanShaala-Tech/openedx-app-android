package org.openedx.course.presentation.home

import android.util.Log
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.openedx.core.BlockType
import org.openedx.core.R
import org.openedx.core.config.Config
import org.openedx.core.data.storage.CorePreferences
import org.openedx.core.domain.helper.VideoPreviewHelper
import org.openedx.core.domain.model.Block
import org.openedx.core.domain.model.CourseComponentStatus
import org.openedx.core.domain.model.CourseDatesBannerInfo
import org.openedx.core.domain.model.CourseProgress
import org.openedx.core.domain.model.CourseStructure
import org.openedx.core.extension.getChapterBlocks
import org.openedx.core.extension.getSequentialBlocks
import org.openedx.core.extension.getVerticalBlocks
import org.openedx.core.extension.safeDivBy
import org.openedx.core.module.DownloadWorkerController
import org.openedx.core.module.db.DownloadDao
import org.openedx.core.module.download.BaseDownloadViewModel
import org.openedx.core.module.download.DownloadHelper
import org.openedx.core.presentation.CoreAnalytics
import org.openedx.core.presentation.dialog.downloaddialog.DownloadDialogManager
import org.openedx.core.system.connection.NetworkConnection
import org.openedx.core.system.notifier.CourseDatesShifted
import org.openedx.core.system.notifier.CourseNotifier
import org.openedx.core.system.notifier.CourseOpenBlock
import org.openedx.core.system.notifier.CourseProgressLoaded
import org.openedx.core.system.notifier.CourseStructureUpdated
import org.openedx.course.domain.interactor.CourseInteractor
import org.openedx.course.presentation.CourseAnalytics
import org.openedx.course.presentation.CourseAnalyticsEvent
import org.openedx.course.presentation.CourseAnalyticsKey
import org.openedx.course.presentation.CourseRouter
import org.openedx.course.presentation.unit.container.CourseViewMode
import org.openedx.foundation.extension.isInternetError
import org.openedx.foundation.presentation.UIMessage
import org.openedx.foundation.system.ResourceManager
import org.openedx.foundation.utils.FileUtil
import org.openedx.course.R as courseR

class CourseHomeViewModel(
    val courseId: String,
    private val courseTitle: String,
    val config: Config,
    private val interactor: CourseInteractor,
    private val resourceManager: ResourceManager,
    private val courseNotifier: CourseNotifier,
    private val networkConnection: NetworkConnection,
    private val preferencesManager: CorePreferences,
    private val analytics: CourseAnalytics,
    private val downloadDialogManager: DownloadDialogManager,
    private val fileUtil: FileUtil,
    val courseRouter: CourseRouter,
    private val videoPreviewHelper: VideoPreviewHelper,
    coreAnalytics: CoreAnalytics,
    downloadDao: DownloadDao,
    workerController: DownloadWorkerController,
    downloadHelper: DownloadHelper,
) : BaseDownloadViewModel(
    downloadDao,
    preferencesManager,
    workerController,
    coreAnalytics,
    downloadHelper
) {
    val isCourseDropdownNavigationEnabled get() = config.getCourseUIConfig().isCourseDropdownNavigationEnabled

    private val _uiState = MutableStateFlow<CourseHomeUIState>(CourseHomeUIState.Waiting)
    val uiState: StateFlow<CourseHomeUIState>
        get() = _uiState.asStateFlow()

    private val _uiMessage = MutableSharedFlow<UIMessage>()
    val uiMessage: SharedFlow<UIMessage>
        get() = _uiMessage.asSharedFlow()

    var savedLiveSessionsTab: String = "today"
    private var todayPage = 1
    private var upcomingPage = 1
    private var pastPage = 1
    private var isLoadingMoreLiveSessions = false

    private val _resumeBlockId = MutableSharedFlow<String>()
    val resumeBlockId: SharedFlow<String>
        get() = _resumeBlockId.asSharedFlow()

    private var resumeSectionBlock: Block? = null
    private var resumeVerticalBlock: Block? = null

    private val isCourseExpandableSectionsEnabled get() = config.getCourseUIConfig().isCourseDropdownNavigationEnabled

    val userName get() = preferencesManager.user?.name ?: "Learner"
    val userID get() = preferencesManager.user?.id?.toString() ?: ""

    private val courseSubSections = mutableMapOf<String, MutableList<Block>>()
    private val subSectionsDownloadsCount = mutableMapOf<String, Int>()
    val courseSubSectionUnit = mutableMapOf<String, Block?>()
    private val courseVideos = mutableMapOf<String, MutableList<Block>>()
    private val courseAssignments = mutableListOf<Block>()

    init {
        viewModelScope.launch {
            courseNotifier.notifier.collect { event ->
                when (event) {
                    is CourseStructureUpdated -> {
                        if (event.courseId == courseId) {
                            getCourseData()
                        }
                    }

                    is CourseOpenBlock -> {
                        _resumeBlockId.emit(event.blockId)
                    }

                    is CourseProgressLoaded -> {
                        getCourseProgress()
                    }
                }
            }
        }

        viewModelScope.launch {
            downloadModelsStatusFlow.collect {
                if (_uiState.value is CourseHomeUIState.CourseData) {
                    val state = _uiState.value as CourseHomeUIState.CourseData
                    _uiState.value = CourseHomeUIState.CourseData(
                        courseStructure = state.courseStructure,
                        downloadedState = it.toMap(),
                        resumeComponent = state.resumeComponent,
                        resumeUnitTitle = resumeVerticalBlock?.displayName ?: "",
                        courseSubSections = courseSubSections,
                        subSectionsDownloadsCount = subSectionsDownloadsCount,
                        datesBannerInfo = state.datesBannerInfo,
                        useRelativeDates = preferencesManager.isRelativeDatesEnabled,
                        next = state.next,
                        courseProgress = state.courseProgress,
                        courseVideos = courseVideos,
                        courseAssignments = courseAssignments,
                        videoPreview = state.videoPreview,
                        videoProgress = state.videoProgress,
                        announcements = state.announcements,
                        liveClassesToday = state.liveClassesToday,
                        liveClassesUpcoming = state.liveClassesUpcoming,
                        liveClassesPast = state.liveClassesPast
                    )
                }
            }
        }

        getCourseData()
    }

    override fun saveDownloadModels(folder: String, courseId: String, id: String) {
        if (preferencesManager.videoSettings.wifiDownloadOnly) {
            if (networkConnection.isWifiConnected()) {
                super.saveDownloadModels(folder, courseId, id)
            } else {
                viewModelScope.launch {
                    _uiMessage.emit(
                        UIMessage.ToastMessage(
                            resourceManager.getString(courseR.string.course_can_download_only_with_wifi)
                        )
                    )
                }
            }
        } else {
            super.saveDownloadModels(folder, courseId, id)
        }
    }

    fun getCourseData() {
        getCourseDataInternal()
    }

    private fun getCourseDataInternal() {
        _uiState.value = CourseHomeUIState.Loading
        viewModelScope.launch {
            try {
                // 1. Fetch essential data (Structure and Status) first
                val courseStructure = runCatching { interactor.getCourseStructure(courseId, false) }.getOrNull()
                val blocks = courseStructure?.blockData ?: emptyList()
                val courseStatus = runCatching { interactor.getCourseStatus(courseId) }.getOrNull()

                if (courseStructure != null) {
                    // 2. Initial render with essential data
                    initializeCourseData(
                        blocks = blocks,
                        courseStructure = courseStructure,
                        courseStatus = courseStatus,
                        datesBannerInfo = CourseDatesBannerInfo(
                            missedDeadlines = false,
                            missedGatedContent = false,
                            verifiedUpgradeLink = "",
                            contentTypeGatingEnabled = false,
                            hasEnded = false
                        ),
                        courseProgress = null
                    )
                }

                // 3. Fetch auxiliary data in parallel and update UI incrementally
                coroutineScope {
                    launch {
                        try {
                            val datesResult = interactor.getCourseDates(courseId)
                            updateUiData { it.copy(datesBannerInfo = datesResult.courseBanner) }
                        } catch (e: Exception) {
                            Log.e("CourseHomeViewModel", "Error fetching dates", e)
                        }
                    }

                    launch {
                        try {
                            interactor.getCourseProgress(courseId, false, false)
                                .collect { progress ->
                                    updateUiData { it.copy(courseProgress = progress) }
                                }
                        } catch (e: Exception) {
                            Log.e("CourseHomeViewModel", "Error fetching progress", e)
                        }
                    }

                    launch {
                        try {
                            val announcements = interactor.getAnnouncements(courseId)
                            updateUiData { it.copy(announcements = announcements) }
                        } catch (e: Exception) {
                            Log.e("CourseHomeViewModel", "Error fetching announcements", e)
                        }
                    }

                    launch {
                        try {
                            val response = interactor.getLiveClasses(courseId, "today", 1)
                            todayPage = 1
                            val hasMore = checkHasMore(response.pagination, 1, response.results.size)
                            updateUiData { 
                                it.copy(
                                    liveClassesToday = response.results,
                                    liveClassesTodayHasMore = hasMore
                                ) 
                            }
                        } catch (e: Exception) {
                            Log.e("CourseHomeViewModel", "Error fetching live today", e)
                        }
                    }

                    launch {
                        try {
                            val response = interactor.getLiveClasses(courseId, "upcoming", 1)
                            upcomingPage = 1
                            val hasMore = checkHasMore(response.pagination, 1, response.results.size)
                            updateUiData { 
                                it.copy(
                                    liveClassesUpcoming = response.results,
                                    liveClassesUpcomingHasMore = hasMore
                                ) 
                            }
                        } catch (e: Exception) {
                            Log.e("CourseHomeViewModel", "Error fetching live upcoming", e)
                        }
                    }

                    launch {
                        try {
                            val response = interactor.getLiveClasses(courseId, "past", 1)
                            pastPage = 1
                            val hasMore = checkHasMore(response.pagination, 1, response.results.size)
                            updateUiData { 
                                it.copy(
                                    liveClassesPast = response.results,
                                    liveClassesPastHasMore = hasMore
                                ) 
                            }
                        } catch (e: Exception) {
                            Log.e("CourseHomeViewModel", "Error fetching live past", e)
                        }
                    }

                    launch {
                        try {
                            val ongoing = interactor.getOngoingSession(courseId).result
                            updateUiData { it.copy(ongoingSession = ongoing) }
                        } catch (e: Exception) {
                            Log.e("CourseHomeViewModel", "Error fetching ongoing session", e)
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e("CourseHomeViewModel", "Error fetching essential course data", e)
                handleCourseDataError(e)
            }
        }
    }

    private fun checkHasMore(pagination: org.openedx.core.data.model.Pagination, currentPage: Int, currentCount: Int): Boolean {
        val numPages = pagination.numPages ?: 0
        val hasNextUrl = !pagination.next.isNullOrEmpty()
        val totalCount = pagination.count ?: 0
        return if (numPages > 0) {
            currentPage < numPages
        } else if (hasNextUrl) {
            true
        } else if (totalCount > 0) {
            currentCount < totalCount
        } else {
            false
        }
    }

    fun loadMoreLiveSessions(tab: String) {
        if (isLoadingMoreLiveSessions) return
        val currentCourseData = _uiState.value as? CourseHomeUIState.CourseData ?: return

        val (currentPage, hasMore) = when (tab) {
            "today" -> Pair(todayPage, currentCourseData.liveClassesTodayHasMore)
            "upcoming" -> Pair(upcomingPage, currentCourseData.liveClassesUpcomingHasMore)
            "past" -> Pair(pastPage, currentCourseData.liveClassesPastHasMore)
            else -> Pair(1, false)
        }

        if (!hasMore) return

        isLoadingMoreLiveSessions = true
        updateUiData { it.copy(isLoadingMoreLiveSessions = true) }

        viewModelScope.launch {
            try {
                val nextPage = currentPage + 1
                val response = interactor.getLiveClasses(courseId, tab, nextPage)
                val newSessions = response.results

                when (tab) {
                    "today" -> {
                        todayPage = nextPage
                        val updatedList = currentCourseData.liveClassesToday + newSessions
                        val stillHasMore = checkHasMore(response.pagination, nextPage, updatedList.size)
                        updateUiData {
                            it.copy(
                                liveClassesToday = updatedList,
                                liveClassesTodayHasMore = stillHasMore,
                                isLoadingMoreLiveSessions = false
                            )
                        }
                    }
                    "upcoming" -> {
                        upcomingPage = nextPage
                        val updatedList = currentCourseData.liveClassesUpcoming + newSessions
                        val stillHasMore = checkHasMore(response.pagination, nextPage, updatedList.size)
                        updateUiData {
                            it.copy(
                                liveClassesUpcoming = updatedList,
                                liveClassesUpcomingHasMore = stillHasMore,
                                isLoadingMoreLiveSessions = false
                            )
                        }
                    }
                    "past" -> {
                        pastPage = nextPage
                        val updatedList = currentCourseData.liveClassesPast + newSessions
                        val stillHasMore = checkHasMore(response.pagination, nextPage, updatedList.size)
                        updateUiData {
                            it.copy(
                                liveClassesPast = updatedList,
                                liveClassesPastHasMore = stillHasMore,
                                isLoadingMoreLiveSessions = false
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e("CourseHomeViewModel", "Error loading more live sessions for $tab", e)
                updateUiData { it.copy(isLoadingMoreLiveSessions = false) }
            } finally {
                isLoadingMoreLiveSessions = false
            }
        }
    }

    private fun updateUiData(block: (CourseHomeUIState.CourseData) -> CourseHomeUIState.CourseData) {
        val currentState = _uiState.value
        if (currentState is CourseHomeUIState.CourseData) {
            _uiState.value = block(currentState)
        }
    }

    private suspend fun initializeCourseData(
        blocks: List<Block>,
        courseStructure: CourseStructure,
        courseStatus: CourseComponentStatus?,
        datesBannerInfo: CourseDatesBannerInfo,
        courseProgress: CourseProgress?,
        announcements: List<org.openedx.core.domain.model.AnnouncementModel> = emptyList(),
        liveClassesToday: List<org.openedx.core.data.model.LiveClassModel> = emptyList(),
        liveClassesUpcoming: List<org.openedx.core.data.model.LiveClassModel> = emptyList(),
        liveClassesPast: List<org.openedx.core.data.model.LiveClassModel> = emptyList(),
        ongoingSession: org.openedx.core.data.model.OngoingSessionModel? = null
    ) {
        setBlocks(blocks)
        courseSubSections.clear()
        courseSubSectionUnit.clear()
        courseVideos.clear()
        courseAssignments.clear()

        // Collect all assignments from the original blocks
        val allAssignments = blocks
            .filter { !it.assignmentProgress?.assignmentType.isNullOrEmpty() }
            .filter { it.graded }
            .sortedWith(
                compareBy<Block> { it.due == null }
                    .thenBy { it.due }
            )
        courseAssignments.addAll(allAssignments)

        sortBlocks(blocks)
        initDownloadModelsStatus()
        val nextSection = findFirstChapterWithIncompleteDescendants(blocks)

        // Get video data
        val allVideos = courseVideos.values.flatten()
        val firstIncompleteVideo = allVideos.find { !it.isCompleted() }
        val videoProgress = if (firstIncompleteVideo != null) {
            try {
                val videoProgressEntity = interactor.getVideoProgress(firstIncompleteVideo.id)
                val videoTime = videoProgressEntity.videoTime?.toFloat()
                val videoDuration = videoProgressEntity.duration?.toFloat()
                val progress = if (videoTime != null && videoDuration != null) {
                    videoTime.safeDivBy(videoDuration)
                } else {
                    null
                }
                progress?.coerceIn(0f, 1f)
            } catch (_: Exception) {
                0f
            }
        } else {
            0f
        }

        _uiState.value = CourseHomeUIState.CourseData(
            courseStructure = courseStructure,
            next = nextSection,
            downloadedState = getDownloadModelsStatus(),
            resumeComponent = getResumeBlock(blocks, courseStatus?.lastVisitedBlockId ?: ""),
            resumeUnitTitle = resumeVerticalBlock?.displayName ?: "",
            courseSubSections = courseSubSections,
            subSectionsDownloadsCount = subSectionsDownloadsCount,
            datesBannerInfo = datesBannerInfo,
            useRelativeDates = preferencesManager.isRelativeDatesEnabled,
            courseProgress = courseProgress,
            courseVideos = courseVideos,
            courseAssignments = courseAssignments,
            videoPreview = (_uiState.value as? CourseHomeUIState.CourseData)?.videoPreview,
            videoProgress = videoProgress,
            announcements = announcements,
            liveClassesToday = liveClassesToday,
            liveClassesUpcoming = liveClassesUpcoming,
            liveClassesPast = liveClassesPast,
            ongoingSession = ongoingSession
        )
        getVideoPreview(firstIncompleteVideo)
    }

    private fun getVideoPreview(videoBlock: Block?) {
        viewModelScope.launch(Dispatchers.IO) {
            val videoPreview = videoBlock?.let { block ->
                videoPreviewHelper.getVideoPreview(block, null)
            }
            _uiState.value = (_uiState.value as? CourseHomeUIState.CourseData)
                ?.copy(
                    videoPreview = videoPreview
                ) ?: return@launch
        }
    }

    private suspend fun handleCourseDataError(e: Throwable?) {
        _uiState.value = CourseHomeUIState.Error
        val errorMessage = when {
            e?.isInternetError() == true -> R.string.core_error_no_connection
            else -> R.string.core_error_unknown_error
        }
        _uiMessage.emit(UIMessage.SnackBarMessage(resourceManager.getString(errorMessage)))
    }

    private fun sortBlocks(blocks: List<Block>): List<Block> {
        if (blocks.isEmpty()) return emptyList()

        val resultBlocks = mutableListOf<Block>()
        blocks.forEach { block ->
            if (block.type == BlockType.CHAPTER) {
                resultBlocks.add(block)
                processDescendants(block, blocks)
            }
        }
        return resultBlocks
    }

    private fun processDescendants(block: Block, blocks: List<Block>) {
        block.descendants.forEach { descendantId ->
            val sequentialBlock = blocks.find { it.id == descendantId } ?: return@forEach
            addSequentialBlockToSubSections(block, sequentialBlock)
            courseSubSectionUnit[sequentialBlock.id] =
                sequentialBlock.getFirstDescendantBlock(blocks)
            subSectionsDownloadsCount[sequentialBlock.id] =
                sequentialBlock.getDownloadsCount(blocks)
            addDownloadableChildrenForSequentialBlock(sequentialBlock)

            // Add video processing logic
            val verticalBlocks = blocks.filter { block ->
                block.id in sequentialBlock.descendants
            }
            val videoBlocks = blocks.filter { block ->
                verticalBlocks.any { vertical -> block.id in vertical.descendants } && block.type == BlockType.VIDEO
            }
            addToVideos(block, videoBlocks)
        }
    }

    private fun addSequentialBlockToSubSections(block: Block, sequentialBlock: Block) {
        courseSubSections.getOrPut(block.id) { mutableListOf() }.add(sequentialBlock)
    }

    private fun addToVideos(chapterBlock: Block, videoBlocks: List<Block>) {
        courseVideos.getOrPut(chapterBlock.id) { mutableListOf() }.addAll(videoBlocks)
    }

    fun getBlockParent(blockId: String): Block? {
        return allBlocks.values.find { blockId in it.descendants }
    }

    private fun getResumeBlock(
        blocks: List<Block>,
        continueBlockId: String,
    ): Block? {
        val resumeBlock = blocks.firstOrNull { it.id == continueBlockId }
        resumeVerticalBlock =
            blocks.getVerticalBlocks().find { it.descendants.contains(resumeBlock?.id) }
        resumeSectionBlock =
            blocks.getSequentialBlocks().find { it.descendants.contains(resumeVerticalBlock?.id) }
        return resumeBlock
    }

    /**
     * Finds the first chapter which has incomplete descendants and returns it as a Pair<Block, Block>
     * where the first Block is the chapter and the second Block is the first incomplete subsection
     */
    private fun findFirstChapterWithIncompleteDescendants(blocks: List<Block>): Pair<Block, Block>? {
        val incompleteChapterBlock = blocks.getChapterBlocks().find { !it.isCompleted() }
        val incompleteSubsection = incompleteChapterBlock?.let {
            findFirstIncompleteSubsection(it, blocks)
        }
        return if (incompleteChapterBlock != null && incompleteSubsection != null) {
            Pair(incompleteChapterBlock, incompleteSubsection)
        } else {
            null
        }
    }

    private fun findFirstIncompleteSubsection(chapter: Block, blocks: List<Block>): Block? {
        // Get all sequential blocks (subsections) in this chapter
        val sequentialBlocks = chapter.descendants.mapNotNull { descendantId ->
            blocks.find { it.id == descendantId && it.type == BlockType.SEQUENTIAL }
        }
        return sequentialBlocks.find { !it.isCompleted() }
    }

    fun resetCourseDatesBanner(onResetDates: (Boolean) -> Unit) {
        viewModelScope.launch {
            try {
                interactor.resetCourseDates(courseId = courseId)
                getCourseData()
                courseNotifier.send(CourseDatesShifted)
                onResetDates(true)
            } catch (e: Exception) {
                if (e.isInternetError()) {
                    _uiMessage.emit(
                        UIMessage.SnackBarMessage(
                            resourceManager.getString(R.string.core_error_no_connection)
                        )
                    )
                } else {
                    _uiMessage.emit(
                        UIMessage.SnackBarMessage(
                            resourceManager.getString(R.string.core_dates_shift_dates_unsuccessful_msg)
                        )
                    )
                }
                onResetDates(false)
            }
        }
    }

    fun openBlock(fragmentManager: FragmentManager, blockId: String) {
        viewModelScope.launch {
            try {
                val courseStructure = interactor.getCourseStructure(courseId, false)
                val blocks = courseStructure.blockData
                getResumeBlock(blocks, blockId)
                resumeBlock(fragmentManager, blockId)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun openAssignmentBlock(fragmentManager: FragmentManager, blockId: String) {
        viewModelScope.launch {
            try {
                val courseStructure = interactor.getCourseStructure(courseId, false)
                val blocks = courseStructure.blockData

                val targetBlock = blocks.firstOrNull { it.id == blockId }
                val verticalBlock = when (targetBlock?.type) {
                    BlockType.VERTICAL -> targetBlock
                    BlockType.SEQUENTIAL -> blocks.getVerticalBlocks().firstOrNull { it.id in targetBlock.descendants }
                    else -> blocks.getVerticalBlocks().find { it.descendants.contains(blockId) }
                }
                val sectionBlock = if (verticalBlock != null) {
                    blocks.getSequentialBlocks().find { it.descendants.contains(verticalBlock.id) }
                } else null

                val componentId = if (targetBlock != null && !targetBlock.type.isContainer()) {
                    blockId
                } else ""

                if (verticalBlock != null) {
                    logAssignmentClick(blockId)
                    if (isCourseExpandableSectionsEnabled) {
                        courseRouter.navigateToCourseContainer(
                            fm = fragmentManager,
                            courseId = courseId,
                            unitId = verticalBlock.id,
                            componentId = componentId,
                            mode = CourseViewMode.FULL
                        )
                    } else if (sectionBlock != null) {
                        courseRouter.navigateToCourseSubsections(
                            fragmentManager,
                            courseId = courseId,
                            subSectionId = sectionBlock.id,
                            mode = CourseViewMode.FULL,
                            unitId = verticalBlock.id,
                            componentId = componentId
                        )
                    } else {
                        courseRouter.navigateToCourseContainer(
                            fm = fragmentManager,
                            courseId = courseId,
                            unitId = verticalBlock.id,
                            componentId = componentId,
                            mode = CourseViewMode.FULL
                        )
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    private fun resumeBlock(fragmentManager: FragmentManager, blockId: String) {
        resumeSectionBlock?.let { subSection ->
            resumeCourseTappedEvent(subSection.id)
            resumeVerticalBlock?.let { unit ->
                if (isCourseExpandableSectionsEnabled) {
                    courseRouter.navigateToCourseContainer(
                        fm = fragmentManager,
                        courseId = courseId,
                        unitId = unit.id,
                        componentId = blockId,
                        mode = CourseViewMode.FULL
                    )
                } else {
                    courseRouter.navigateToCourseSubsections(
                        fragmentManager,
                        courseId = courseId,
                        subSectionId = subSection.id,
                        mode = CourseViewMode.FULL,
                        unitId = unit.id,
                        componentId = blockId
                    )
                }
            }
        }
    }

    fun openPastMeetingBlock(fragmentManager: FragmentManager, blockId: String) {
        viewModelScope.launch {
            try {
                val courseStructure = interactor.getCourseStructure(courseId, false)
                val blocks = courseStructure.blockData
                
                val resumeBlock = blocks.firstOrNull { it.id == blockId }
                val verticalBlock = if (resumeBlock?.type == org.openedx.core.BlockType.VERTICAL) {
                    resumeBlock
                } else {
                    blocks.getVerticalBlocks().find { it.descendants.contains(resumeBlock?.id) }
                }
                val sectionBlock = blocks.getSequentialBlocks().find { it.descendants.contains(verticalBlock?.id) }
                
                if (sectionBlock != null && verticalBlock != null) {
                    if (isCourseExpandableSectionsEnabled) {
                        courseRouter.navigateToCourseContainer(
                            fm = fragmentManager,
                            courseId = courseId,
                            unitId = verticalBlock.id,
                            componentId = blockId,
                            mode = CourseViewMode.FULL
                        )
                    } else {
                        courseRouter.navigateToCourseSubsections(
                            fragmentManager,
                            courseId = courseId,
                            subSectionId = sectionBlock.id,
                            mode = CourseViewMode.FULL,
                            unitId = verticalBlock.id,
                            componentId = blockId
                        )
                    }
                } else {
                    showRecordingNotExistMessage()
                }
            } catch (e: Exception) {
                e.printStackTrace()
                showRecordingNotExistMessage()
            }
        }
    }

    fun showRecordingNotExistMessage() {
        viewModelScope.launch {
            _uiMessage.emit(UIMessage.SnackBarMessage("This recording does not exist."))
        }
    }

    fun downloadBlocks(blocksIds: List<String>, fragmentManager: FragmentManager) {
        viewModelScope.launch {
            val courseData = _uiState.value as? CourseHomeUIState.CourseData ?: return@launch

            val subSectionsBlocks =
                courseData.courseSubSections.values.flatten().filter { it.id in blocksIds }

            val blocks = subSectionsBlocks.flatMap { subSectionsBlock ->
                val verticalBlocks =
                    allBlocks.values.filter { it.id in subSectionsBlock.descendants }
                allBlocks.values.filter { it.id in verticalBlocks.flatMap { it.descendants } }
            }

            val downloadableBlocks = blocks.filter { it.isDownloadable }
            val downloadingBlocks = blocksIds.filter { isBlockDownloading(it) }
            val isAllBlocksDownloaded = downloadableBlocks.all { isBlockDownloaded(it.id) }

            val notDownloadedSubSectionBlocks = subSectionsBlocks.mapNotNull { subSectionsBlock ->
                val verticalBlocks =
                    allBlocks.values.filter { it.id in subSectionsBlock.descendants }
                val notDownloadedBlocks = allBlocks.values.filter {
                    it.id in verticalBlocks.flatMap { it.descendants } && it.isDownloadable && !isBlockDownloaded(
                        it.id
                    )
                }
                if (notDownloadedBlocks.isNotEmpty()) {
                    subSectionsBlock
                } else {
                    null
                }
            }

            val requiredSubSections = notDownloadedSubSectionBlocks.ifEmpty {
                subSectionsBlocks
            }

            if (downloadingBlocks.isNotEmpty()) {
                val downloadableChildren =
                    downloadingBlocks.flatMap { getDownloadableChildren(it).orEmpty() }
                if (config.getCourseUIConfig().isCourseDownloadQueueEnabled) {
                    courseRouter.navigateToDownloadQueue(fragmentManager, downloadableChildren)
                } else {
                    downloadableChildren.forEach {
                        if (!isBlockDownloaded(it)) {
                            removeBlockDownloadModel(it)
                        }
                    }
                }
            } else {
                downloadDialogManager.showPopup(
                    subSectionsBlocks = requiredSubSections,
                    courseId = courseId,
                    isBlocksDownloaded = isAllBlocksDownloaded,
                    fragmentManager = fragmentManager,
                    removeDownloadModels = ::removeDownloadModels,
                    saveDownloadModels = { blockId ->
                        saveDownloadModels(fileUtil.getExternalAppDir().path, courseId, blockId)
                    }
                )
            }
        }
    }

    fun getCourseProgress() {
        viewModelScope.launch {
            if (_uiState.value !is CourseHomeUIState.CourseData) {
                _uiState.value = CourseHomeUIState.Loading
            }
            interactor.getCourseProgress(courseId, false, true)
                .catch { e ->
                    if (_uiState.value !is CourseHomeUIState.CourseData) {
                        _uiState.value = CourseHomeUIState.Error
                    }
                }
                .collectLatest { progress ->
                    val currentState = _uiState.value
                    if (currentState is CourseHomeUIState.CourseData) {
                        _uiState.value = currentState.copy(courseProgress = progress)
                    }
                }
        }
    }

    fun logVideoClick(blockId: String) {
        val currentState = uiState.value
        if (currentState is CourseHomeUIState.CourseData) {
            analytics.logEvent(
                CourseAnalyticsEvent.COURSE_HOME_VIDEO_CLICK.eventName,
                buildMap {
                    put(
                        CourseAnalyticsKey.NAME.key,
                        CourseAnalyticsEvent.COURSE_HOME_VIDEO_CLICK.biValue
                    )
                    put(CourseAnalyticsKey.COURSE_ID.key, courseId)
                    put(CourseAnalyticsKey.COURSE_NAME.key, currentState.courseStructure.name)
                    put(CourseAnalyticsKey.BLOCK_ID.key, blockId)
                }
            )
        }
    }

    fun logAssignmentClick(blockId: String) {
        val currentState = uiState.value
        if (currentState is CourseHomeUIState.CourseData) {
            analytics.logEvent(
                CourseAnalyticsEvent.COURSE_HOME_ASSIGNMENT_CLICK.eventName,
                buildMap {
                    put(
                        CourseAnalyticsKey.NAME.key,
                        CourseAnalyticsEvent.COURSE_HOME_ASSIGNMENT_CLICK.biValue
                    )
                    put(CourseAnalyticsKey.COURSE_ID.key, courseId)
                    put(CourseAnalyticsKey.COURSE_NAME.key, currentState.courseStructure.name)
                    put(CourseAnalyticsKey.BLOCK_ID.key, blockId)
                }
            )
        }
    }

    fun viewCertificateTappedEvent() {
        analytics.logEvent(
            CourseAnalyticsEvent.VIEW_CERTIFICATE.eventName,
            buildMap {
                put(CourseAnalyticsKey.NAME.key, CourseAnalyticsEvent.VIEW_CERTIFICATE.biValue)
                put(CourseAnalyticsKey.COURSE_ID.key, courseId)
            }
        )
    }

    private fun resumeCourseTappedEvent(blockId: String) {
        val currentState = uiState.value
        if (currentState is CourseHomeUIState.CourseData) {
            analytics.logEvent(
                CourseAnalyticsEvent.RESUME_COURSE_CLICKED.eventName,
                buildMap {
                    put(
                        CourseAnalyticsKey.NAME.key,
                        CourseAnalyticsEvent.RESUME_COURSE_CLICKED.biValue
                    )
                    put(CourseAnalyticsKey.COURSE_ID.key, courseId)
                    put(CourseAnalyticsKey.COURSE_NAME.key, courseTitle)
                    put(CourseAnalyticsKey.BLOCK_ID.key, blockId)
                }
            )
        }
    }

    fun logSectionSubsectionClick(blockId: String, blockName: String) {
        val currentState = uiState.value
        if (currentState is CourseHomeUIState.CourseData) {
            analytics.logEvent(
                CourseAnalyticsEvent.COURSE_HOME_SECTION_SUBSECTION_CLICK.eventName,
                buildMap {
                    put(
                        CourseAnalyticsKey.NAME.key,
                        CourseAnalyticsEvent.COURSE_HOME_SECTION_SUBSECTION_CLICK.biValue
                    )
                    put(CourseAnalyticsKey.COURSE_ID.key, courseId)
                    put(CourseAnalyticsKey.COURSE_NAME.key, currentState.courseStructure.name)
                    put(CourseAnalyticsKey.BLOCK_ID.key, blockId)
                    put(CourseAnalyticsKey.BLOCK_NAME.key, blockName)
                }
            )
        }
    }

    fun logViewAllContentClick() {
        val currentState = uiState.value
        if (currentState is CourseHomeUIState.CourseData) {
            analytics.logEvent(
                CourseAnalyticsEvent.COURSE_HOME_VIEW_ALL_CONTENT.eventName,
                buildMap {
                    put(
                        CourseAnalyticsKey.NAME.key,
                        CourseAnalyticsEvent.COURSE_HOME_VIEW_ALL_CONTENT.biValue
                    )
                    put(CourseAnalyticsKey.COURSE_ID.key, courseId)
                    put(CourseAnalyticsKey.COURSE_NAME.key, currentState.courseStructure.name)
                }
            )
        }
    }

    fun logViewAllVideosClick() {
        val currentState = uiState.value
        if (currentState is CourseHomeUIState.CourseData) {
            analytics.logEvent(
                CourseAnalyticsEvent.COURSE_HOME_VIEW_ALL_VIDEOS.eventName,
                buildMap {
                    put(
                        CourseAnalyticsKey.NAME.key,
                        CourseAnalyticsEvent.COURSE_HOME_VIEW_ALL_VIDEOS.biValue
                    )
                    put(CourseAnalyticsKey.COURSE_ID.key, courseId)
                    put(CourseAnalyticsKey.COURSE_NAME.key, currentState.courseStructure.name)
                }
            )
        }
    }

    fun logViewAllAssignmentsClick() {
        val currentState = uiState.value
        if (currentState is CourseHomeUIState.CourseData) {
            analytics.logEvent(
                CourseAnalyticsEvent.COURSE_HOME_VIEW_ALL_ASSIGNMENTS.eventName,
                buildMap {
                    put(
                        CourseAnalyticsKey.NAME.key,
                        CourseAnalyticsEvent.COURSE_HOME_VIEW_ALL_ASSIGNMENTS.biValue
                    )
                    put(CourseAnalyticsKey.COURSE_ID.key, courseId)
                    put(CourseAnalyticsKey.COURSE_NAME.key, currentState.courseStructure.name)
                }
            )
        }
    }

    fun logViewProgressClick() {
        val currentState = uiState.value
        if (currentState is CourseHomeUIState.CourseData) {
            analytics.logEvent(
                CourseAnalyticsEvent.COURSE_HOME_GRADES_VIEW_PROGRESS.eventName,
                buildMap {
                    put(
                        CourseAnalyticsKey.NAME.key,
                        CourseAnalyticsEvent.COURSE_HOME_GRADES_VIEW_PROGRESS.biValue
                    )
                    put(CourseAnalyticsKey.COURSE_ID.key, courseId)
                    put(CourseAnalyticsKey.COURSE_NAME.key, currentState.courseStructure.name)
                }
            )
        }
    }

    fun logViewAllAnnouncementsClick() {
        val currentState = uiState.value
        if (currentState is CourseHomeUIState.CourseData) {
            analytics.logEvent(
                CourseAnalyticsEvent.ANNOUNCEMENTS.eventName,
                buildMap {
                    put(
                        CourseAnalyticsKey.NAME.key,
                        CourseAnalyticsEvent.ANNOUNCEMENTS.biValue
                    )
                    put(CourseAnalyticsKey.COURSE_ID.key, courseId)
                    put(CourseAnalyticsKey.COURSE_NAME.key, currentState.courseStructure.name)
                }
            )
        }
    }

    fun joinMeeting(fragmentManager: FragmentManager, meetingUrl: String, topic: String) {
        try {
            _uiState.value = CourseHomeUIState.Waiting // To trigger state update back to CourseData
            getCourseData()

            val joinUrl = meetingUrl

            courseRouter.navigateToWebContent(fragmentManager, topic, joinUrl, "")
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}
