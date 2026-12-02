package org.openedx.course.presentation.unit.video

import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.media3.cast.SessionAvailabilityListener
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.ClippingMediaSource
import androidx.window.layout.WindowMetricsCalculator
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel
import org.koin.core.parameter.parametersOf
import org.openedx.core.presentation.dialog.appreview.AppReviewManager
import org.openedx.core.presentation.dialog.selectorbottomsheet.SelectBottomDialogFragment
import org.openedx.core.presentation.global.viewBinding
import org.openedx.core.ui.ConnectionErrorView
import org.openedx.core.ui.theme.OpenEdXTheme
import org.openedx.core.utils.LocaleUtils
import org.openedx.course.R
import org.openedx.course.databinding.FragmentVideoUnitBinding
import org.openedx.course.presentation.CourseAnalyticsEvent
import org.openedx.course.presentation.CourseAnalyticsKey
import org.openedx.course.presentation.CourseRouter
import org.openedx.course.presentation.ui.VideoSubtitles
import org.openedx.course.presentation.ui.VideoTitle
import org.openedx.foundation.extension.computeWindowSizeClasses
import org.openedx.foundation.extension.dpToPixel
import org.openedx.foundation.extension.objectToString
import org.openedx.foundation.extension.stringToObject
import org.openedx.foundation.presentation.WindowSize
import kotlin.math.roundToInt

class VideoUnitFragment : Fragment(R.layout.fragment_video_unit) {

    private val binding by viewBinding(FragmentVideoUnitBinding::bind)
    private val viewModel by viewModel<EncodedVideoUnitViewModel> {
        parametersOf(
            requireArguments().getString(ARG_COURSE_ID, ""),
            requireArguments().getString(ARG_VIDEO_URL, ""),
            requireArguments().getString(ARG_BLOCK_ID, ""),
        )
    }
    private val router by inject<CourseRouter>()
    private val appReviewManager by inject<AppReviewManager> { parametersOf(requireActivity()) }

    private var windowSize: WindowSize? = null
    private var startTimeMs: Long = 0L
    private var endTimeMs: Long = 0L

    private var lastRunTimestamp = 0L
    private val handler = Handler(Looper.getMainLooper())
    private var videoTimeRunnable: Runnable = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            val deltaMs = if (lastRunTimestamp > 0L) now - lastRunTimestamp else 0L
            lastRunTimestamp = now

            viewModel.getActivePlayer()?.let {
                if (it.isPlaying) {
                    viewModel.setCurrentVideoTime(it.currentPosition)
                    val speed = it.playbackParameters.speed
                    viewModel.addWatchTime(deltaMs, speed)
                }
                if (it.duration > 1000L) {
                    viewModel.duration = it.duration
                    if (it.currentPosition > 0L) {
                        viewModel.checkAndMarkCompleted(
                            it.currentPosition,
                            it.duration,
                            CourseAnalyticsKey.NATIVE.key
                        )
                    }
                }
            }
            handler.postDelayed(this, 200)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        windowSize = computeWindowSizeClasses()
        lifecycle.addObserver(viewModel)
        handler.post(videoTimeRunnable)
        requireArguments().apply {
            viewModel.transcripts = stringToObject<Map<String, String>>(
                getString(ARG_TRANSCRIPT_URL, "")
            ) ?: emptyMap()
            viewModel.isDownloaded = getBoolean(ARG_DOWNLOADED)
            startTimeMs = getLong(ARG_START_TIME_MS, 0L)
            endTimeMs = getLong(ARG_END_TIME_MS, 0L)
        }
        viewModel.downloadSubtitles()
//        viewModel.markTopicCompleted()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.cvVideoTitle?.setContent {
            OpenEdXTheme {
                VideoTitle(text = requireArguments().getString(ARG_TITLE) ?: "")
            }
        }

        binding.connectionError.setContent {
            OpenEdXTheme {
                ConnectionErrorView {
                    binding.connectionError.isVisible =
                        !viewModel.hasInternetConnection && !viewModel.isDownloaded
                }
            }
        }

        binding.subtitles.setContent {
            OpenEdXTheme {
                val state = rememberLazyListState()
                val currentIndex by viewModel.currentIndex.collectAsState(0)
                val transcriptObject by viewModel.transcriptObject.observeAsState()
                VideoSubtitles(
                    listState = state,
                    timedTextObject = transcriptObject,
                    subtitleLanguage = LocaleUtils.getDisplayLanguage(viewModel.transcriptLanguage),
                    showSubtitleLanguage = viewModel.transcripts.size > 1,
                    currentIndex = currentIndex,
                    onTranscriptClick = {
                        viewModel.getActivePlayer()?.apply {
                            seekTo(it.start.mseconds.toLong())
                            play()
                        }
                    },
                    onSettingsClick = {
                        viewModel.getActivePlayer()?.pause()
                        val dialog = SelectBottomDialogFragment.newInstance(
                            LocaleUtils.getLanguages(viewModel.transcripts.keys.toList())
                        )
                        dialog.show(
                            requireActivity().supportFragmentManager,
                            SelectBottomDialogFragment::class.simpleName
                        )
                    }
                )
            }
        }

        binding.connectionError.isVisible =
            !viewModel.hasInternetConnection && !viewModel.isDownloaded

        setupPlayerHeight()

        viewModel.isUpdated.observe(viewLifecycleOwner) { isUpdated ->
            if (isUpdated) {
                initPlayer()
            }
        }

        viewModel.isVideoEnded.observe(viewLifecycleOwner) { isVideoEnded ->
            if (isVideoEnded && !appReviewManager.isDialogShowed) {
                appReviewManager.tryToOpenRateDialog()
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        setupPlayerHeight()
        binding.root.requestLayout()
    }

    private fun setupPlayerHeight() {
        val orientation = resources.configuration.orientation
        val windowMetrics = WindowMetricsCalculator.getOrCreate()
            .computeCurrentWindowMetrics(requireActivity())
        val currentBounds = windowMetrics.bounds
        val layoutParams = binding.cardView.layoutParams as ConstraintLayout.LayoutParams

        if (orientation == Configuration.ORIENTATION_PORTRAIT || windowSize?.isTablet == true) {
            val padding = requireContext().dpToPixel(PLAYER_VIEW_PADDING_DP)
            val width = currentBounds.width() - padding
            val minHeight = requireContext().dpToPixel(MIN_PLAYER_HEIGHT_DP).roundToInt()
            val aspectRatio = VIDEO_ASPECT_RATIO_WIDTH / VIDEO_ASPECT_RATIO_HEIGHT
            val calculatedHeight = (width / aspectRatio).roundToInt()

            val targetHeight = when {
                windowSize?.isTablet == true -> {
                    requireContext().dpToPixel(TABLET_PLAYER_HEIGHT_DP).roundToInt()
                }

                calculatedHeight < minHeight -> {
                    minHeight
                }

                else -> {
                    calculatedHeight
                }
            }
            layoutParams.height = targetHeight
        } else {
            layoutParams.height = 0
        }
        binding.cardView.layoutParams = layoutParams
    }

    override fun onResume() {
        super.onResume()
        viewModel.seekToProgrammatically(viewModel.getCurrentVideoTime())
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    private fun initPlayer() {
        with(binding) {
            playerView.player = viewModel.getActivePlayer()
            playerView.useController = true
            playerView.setShowNextButton(false)
            playerView.setShowPreviousButton(false)
            playerView.setShowFastForwardButton(true)
            playerView.setShowRewindButton(true)
            showVideoControllerIndefinitely(false)

            val movieMetadata = MediaMetadata.Builder()
                .setMediaType(MediaMetadata.MEDIA_TYPE_MOVIE)
                .build()
            val videoUri = if (viewModel.videoUrl.startsWith("/")) {
                android.net.Uri.fromFile(java.io.File(viewModel.videoUrl))
            } else {
                android.net.Uri.parse(viewModel.videoUrl)
            }
            val clippingConfig = if (startTimeMs > 0L || endTimeMs > 0L) {
                MediaItem.ClippingConfiguration.Builder()
                    .apply {
                        if (startTimeMs > 0L) {
                            setStartPositionMs(startTimeMs)
                        }
                        if (endTimeMs > 0L && endTimeMs > startTimeMs) {
                            setEndPositionMs(endTimeMs)
                        }
                    }
                    .build()
            } else {
                MediaItem.ClippingConfiguration.UNSET
            }
            val mediaItem = MediaItem.Builder()
                .setMediaMetadata(movieMetadata)
                .setUri(videoUri)
                .setClippingConfiguration(clippingConfig)
                .build()

            if (!viewModel.isPlayerSetUp) {
                setPlayerMedia(mediaItem)
                viewModel.getActivePlayer()?.prepare()
                viewModel.getActivePlayer()?.playWhenReady = viewModel.isPlaying && isResumed
                viewModel.isPlayerSetUp = true
            }
            viewModel.seekToProgrammatically(viewModel.getCurrentVideoTime())

            viewModel.castPlayer?.setSessionAvailabilityListener(
                object : SessionAvailabilityListener {
                    override fun onCastSessionAvailable() {
                        viewModel.logCastConnection(CourseAnalyticsEvent.CAST_CONNECTED)
                        viewModel.isCastActive = true
                        viewModel.exoPlayer?.pause()
                        playerView.player = viewModel.castPlayer
                        viewModel.castPlayer?.setMediaItem(
                            mediaItem,
                            viewModel.exoPlayer?.currentPosition ?: 0L
                        )
                        viewModel.castPlayer?.playWhenReady = true
                        showVideoControllerIndefinitely(true)
                    }

                    override fun onCastSessionUnavailable() {
                        viewModel.logCastConnection(CourseAnalyticsEvent.CAST_DISCONNECTED)
                        viewModel.isCastActive = false
                        playerView.player = viewModel.exoPlayer
                        viewModel.seekToProgrammatically(viewModel.castPlayer?.currentPosition ?: 0L)
                        viewModel.castPlayer?.stop()
                        viewModel.exoPlayer?.play()
                        showVideoControllerIndefinitely(false)
                    }
                }
            )

            playerView.setFullscreenButtonClickListener {
                if (viewModel.isCastActive) {
                    return@setFullscreenButtonClickListener
                }

                router.navigateToFullScreenVideo(
                    requireActivity().supportFragmentManager,
                    viewModel.videoUrl,
                    viewModel.exoPlayer?.currentPosition ?: 0L,
                    viewModel.blockId,
                    viewModel.courseId,
                    viewModel.isPlaying,
                    startTimeMs,
                    endTimeMs
                )
            }
        }
    }

    @UnstableApi
    override fun onDestroy() {
        if (!requireActivity().isChangingConfigurations) {
            viewModel.releasePlayers()
            viewModel.isPlayerSetUp = false
        }
        handler.removeCallbacks(videoTimeRunnable)
        super.onDestroy()
    }

    @UnstableApi
    private fun showVideoControllerIndefinitely(show: Boolean) {
        if (show) {
            binding.playerView.useController = true
            binding.playerView.controllerAutoShow = false
            binding.playerView.controllerShowTimeoutMs = 0
            binding.playerView.showController()
        } else {
            binding.playerView.useController = true
            binding.playerView.controllerAutoShow = true
            binding.playerView.controllerHideOnTouch = true
            binding.playerView.controllerShowTimeoutMs = CONTROLLER_SHOW_TIMEOUT
            binding.playerView.showController()
        }
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    private fun setPlayerMedia(mediaItem: MediaItem) {
        if (viewModel.videoUrl.endsWith(".m3u8")) {
            val factory = DefaultDataSource.Factory(requireContext())
            val hlsMediaSource: HlsMediaSource =
                HlsMediaSource.Factory(factory).createMediaSource(mediaItem)
            val mediaSource = if (startTimeMs > 0L || endTimeMs > 0L) {
                val startUs = if (startTimeMs > 0L) startTimeMs * 1000L else 0L
                val endUs = if (endTimeMs > 0L && endTimeMs > startTimeMs) endTimeMs * 1000L else C.TIME_END_OF_SOURCE
                ClippingMediaSource.Builder(hlsMediaSource)
                    .setStartPositionUs(startUs)
                    .setEndPositionUs(endUs)
                    .build()
            } else {
                hlsMediaSource
            }
            viewModel.exoPlayer?.setMediaSource(mediaSource, viewModel.getCurrentVideoTime())
        } else {
            viewModel.getActivePlayer()?.setMediaItem(
                mediaItem,
                viewModel.getCurrentVideoTime()
            )
        }
    }

    companion object {
        private const val ARG_BLOCK_ID = "blockId"
        private const val ARG_VIDEO_URL = "videoUrl"
        private const val ARG_TRANSCRIPT_URL = "transcriptUrl"
        private const val ARG_COURSE_ID = "courseId"
        private const val ARG_TITLE = "title"
        private const val ARG_DOWNLOADED = "isDownloaded"
        private const val ARG_START_TIME_MS = "startTimeMs"
        private const val ARG_END_TIME_MS = "endTimeMs"

        private const val PLAYER_VIEW_PADDING_DP = 48
        private const val MIN_PLAYER_HEIGHT_DP = 210
        private const val TABLET_PLAYER_HEIGHT_DP = 320
        private const val VIDEO_ASPECT_RATIO_WIDTH = 16f
        private const val VIDEO_ASPECT_RATIO_HEIGHT = 9f
        private const val CONTROLLER_SHOW_TIMEOUT = 2000

        fun newInstance(
            blockId: String,
            courseId: String,
            videoUrl: String,
            transcriptsUrl: Map<String, String>,
            title: String,
            isDownloaded: Boolean,
            startTimeMs: Long = 0L,
            endTimeMs: Long = 0L,
        ): VideoUnitFragment {
            val fragment = VideoUnitFragment()
            fragment.arguments = bundleOf(
                ARG_BLOCK_ID to blockId,
                ARG_COURSE_ID to courseId,
                ARG_VIDEO_URL to videoUrl,
                ARG_TRANSCRIPT_URL to objectToString(transcriptsUrl),
                ARG_TITLE to title,
                ARG_DOWNLOADED to isDownloaded,
                ARG_START_TIME_MS to startTimeMs,
                ARG_END_TIME_MS to endTimeMs
            )
            return fragment
        }
    }
}
