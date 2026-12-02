package org.openedx.course.presentation.unit.container

import androidx.fragment.app.Fragment
import androidx.viewpager2.adapter.FragmentStateAdapter
import org.openedx.core.FragmentViewType
import org.openedx.core.domain.model.Block
import org.openedx.core.module.db.DownloadModel
import org.openedx.course.presentation.unit.NotAvailableUnitFragment
import org.openedx.course.presentation.unit.NotAvailableUnitType
import org.openedx.course.presentation.unit.html.HtmlUnitFragment
import org.openedx.course.presentation.unit.pdf.PdfUnitFragment
import org.openedx.course.presentation.unit.video.VideoUnitFragment
import org.openedx.course.presentation.unit.video.YoutubeVideoUnitFragment
import org.openedx.course.presentation.unit.zoom.ZoomUnitFragment
import org.openedx.discussion.presentation.threads.DiscussionThreadsFragment
import org.openedx.discussion.presentation.topics.DiscussionTopicsViewModel
import java.io.File

class CourseUnitContainerAdapter(
    fragment: Fragment,
    val blocks: List<Block>,
    private val viewModel: CourseUnitContainerViewModel,
) : FragmentStateAdapter(fragment) {

    override fun getItemCount(): Int = blocks.size

    override fun createFragment(position: Int): Fragment = unitBlockFragment(blocks[position])

    private fun unitBlockFragment(block: Block): Fragment {
        val downloadedModel = viewModel.getDownloadModelById(block.id)
        val isVideoDownloaded = block.isVideoBlock && downloadedModel != null && File(downloadedModel.path).exists()
        val offlineUrl = downloadedModel?.let { if (File(it.path).isDirectory) it.path + File.separator + "index.html" else it.path } ?: ""
        val noNetwork = !viewModel.hasNetworkConnection

        return when {
            isBlockNotDownloaded(block, noNetwork, isVideoDownloaded, offlineUrl) -> {
                createNotAvailableUnitFragment(block, NotAvailableUnitType.NOT_DOWNLOADED)
            }

            isBlockOfflineUnsupported(block, noNetwork) -> {
                createNotAvailableUnitFragment(block, NotAvailableUnitType.OFFLINE_UNSUPPORTED)
            }

            isVideoBlockAvailable(block, isVideoDownloaded) -> {
                createVideoFragment(block)
            }

            isDiscussionBlockAvailable(block) -> {
                createDiscussionFragment(block)
            }

            block.isPdfBlock -> {
                createPdfUnitFragment(block)
            }

            block.isZoomxBlock -> {
                createZoomUnitFragment(block)
            }

            isSupportedHtmlBlock(block) -> {
                createHtmlUnitFragment(block, downloadedModel, noNetwork, offlineUrl)
            }

            else -> {
                createNotAvailableUnitFragment(block, NotAvailableUnitType.MOBILE_UNSUPPORTED)
            }
        }
    }

    private fun isBlockNotDownloaded(block: Block, noNetwork: Boolean, isVideoDownloaded: Boolean, offlineUrl: String): Boolean {
        if (!noNetwork || !block.isDownloadable) return false
        if (block.isVideoBlock) return !isVideoDownloaded
        return offlineUrl.isEmpty()
    }

    private fun isBlockOfflineUnsupported(block: Block, noNetwork: Boolean): Boolean {
        return noNetwork && !block.isDownloadable
    }

    private fun isVideoBlockAvailable(block: Block, isVideoDownloaded: Boolean = false): Boolean {
        val encodedVideos = block.studentViewData?.encodedVideos
        val hasVideo = encodedVideos?.hasVideoUrl == true || encodedVideos?.hasYoutubeUrl == true
        return block.isVideoBlock && (isVideoDownloaded || hasVideo)
    }

    private fun isDiscussionBlockAvailable(block: Block): Boolean {
        val topicId = block.studentViewData?.topicId
        return block.isDiscussionBlock && !topicId.isNullOrEmpty()
    }

    private fun isSupportedHtmlBlock(block: Block): Boolean {
        return block.isHTMLBlock ||
                block.isProblemBlock ||
                block.isOpenAssessmentBlock ||
                block.isDragAndDropBlock ||
                block.isWordCloudBlock ||
                block.isLTIConsumerBlock ||
                block.isSurveyBlock ||
                block.isGoogleCalendarBlock ||
                block.isScormBlock ||
                block.isEdxSgaBlock ||
                block.isPollBlock ||
                block.isTasBlock ||
                block.isQuickQuizMakerBlock ||
                block.isGoogleDocumentBlock ||
                block.isH5PBlock ||
                block.isFeedbackBlock ||
                block.isFillBlankBlock ||
                block.isMatchColumnBlock
    }

    private fun createHtmlUnitFragment(
        block: Block,
        downloadedModel: DownloadModel?,
        noNetwork: Boolean,
        offlineUrl: String
    ): Fragment {
        val lastModified = if (downloadedModel != null && noNetwork) {
            downloadedModel.lastModified ?: ""
        } else {
            ""
        }
        return HtmlUnitFragment.newInstance(
            block.id,
            block.studentViewUrl,
            viewModel.courseId,
            offlineUrl,
            lastModified,
            block.type.name
        )
    }

    private fun createNotAvailableUnitFragment(block: Block, type: NotAvailableUnitType): Fragment {
        return NotAvailableUnitFragment.newInstance(block.id, block.lmsWebUrl, type)
    }

    private fun createVideoFragment(block: Block): Fragment {
        val encodedVideos = block.studentViewData?.encodedVideos
        val transcripts = block.studentViewData?.transcripts ?: emptyMap()
        val downloadedModel = viewModel.getDownloadModelById(block.id)
        val isDownloaded = downloadedModel?.path?.let { File(it).exists() } == true
        val videoUrl = if (isDownloaded) downloadedModel?.path.orEmpty() else encodedVideos?.videoUrl.orEmpty()

        return if (videoUrl.isNotEmpty()) {
            VideoUnitFragment.newInstance(
                block.id,
                viewModel.courseId,
                videoUrl,
                transcripts,
                block.displayName,
                isDownloaded,
                block.startTimeMs ?: 0L,
                block.endTimeMs ?: 0L
            )
        } else {
            YoutubeVideoUnitFragment.newInstance(
                block.id,
                viewModel.courseId,
                encodedVideos?.youtube?.url ?: "",
                transcripts,
                block.displayName
            )
        }
    }

    private fun createDiscussionFragment(block: Block): Fragment {
        return DiscussionThreadsFragment.newInstance(
            DiscussionTopicsViewModel.TOPIC,
            viewModel.courseId,
            block.studentViewData?.topicId ?: "",
            block.displayName,
            FragmentViewType.MAIN_CONTENT.name,
            block.id
        )
    }

    private fun createPdfUnitFragment(block: Block): Fragment {
        val pdfUrl = if (!block.pdfWebUrl.isNullOrEmpty()) block.pdfWebUrl else block.studentViewUrl
        return PdfUnitFragment.newInstance(
            block.id,
            viewModel.courseId,
            pdfUrl.orEmpty(),
            block.displayName
        )
    }

    private fun createZoomUnitFragment(block: Block): Fragment {
        return ZoomUnitFragment.newInstance(
            block.id,
            viewModel.courseId
        )
    }
}
