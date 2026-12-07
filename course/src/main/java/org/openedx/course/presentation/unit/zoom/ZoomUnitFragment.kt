package org.openedx.course.presentation.unit.zoom

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.OnBackPressedCallback
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Card
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedButton
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import org.koin.androidx.viewmodel.ext.android.viewModel
import org.koin.core.parameter.parametersOf
import org.openedx.core.ui.theme.OpenEdXTheme
import org.openedx.core.ui.theme.appColors
import org.openedx.core.ui.theme.appTypography
import org.openedx.course.R
import us.zoom.sdk.MeetingParameter
import us.zoom.sdk.MeetingServiceListener
import us.zoom.sdk.MeetingStatus
import us.zoom.sdkhelper.ZoomMeetingHelper

class ZoomUnitFragment : Fragment() {

    private val viewModel by viewModel<ZoomUnitViewModel> {
        parametersOf(
            requireArguments().getString(ARG_BLOCK_ID, ""),
            requireArguments().getString(ARG_COURSE_ID, "")
        )
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ) = ComposeView(requireContext()).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent {
            ZoomUnitView(viewModel)
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val helper = ZoomMeetingHelper.getInstance()
                if (helper.isMeetingOngoing() && helper.checkOverlayPermission(activity)) {
                    helper.showMiniMeetingWindow()
                }
                isEnabled = false
                val parent = parentFragment
                if (parent is org.openedx.course.presentation.unit.container.CourseUnitContainerFragment) {
                    parent.handleBackNavigation()
                } else {
                    requireActivity().onBackPressedDispatcher.onBackPressed()
                }
                isEnabled = true
            }
        })
    }

    companion object {
        private const val ARG_BLOCK_ID = "blockId"
        private const val ARG_COURSE_ID = "courseId"

        fun newInstance(
            blockId: String,
            courseId: String
        ): ZoomUnitFragment {
            val fragment = ZoomUnitFragment()
            fragment.arguments = bundleOf(
                ARG_BLOCK_ID to blockId,
                ARG_COURSE_ID to courseId
            )
            return fragment
        }
    }
}

@Composable
fun ZoomUnitView(viewModel: ZoomUnitViewModel) {
    val block by viewModel.block.collectAsState()
    val context = LocalContext.current
    val userName = viewModel.userName
    val userEmail = viewModel.userId

    var isMeetingOngoing by remember { mutableStateOf(ZoomMeetingHelper.getInstance().isMeetingOngoing()) }

    DisposableEffect(Unit) {
        val helper = ZoomMeetingHelper.getInstance()
        val listener = object : MeetingServiceListener {
            override fun onMeetingStatusChanged(
                meetingStatus: MeetingStatus?,
                errorCode: Int,
                internalErrorCode: Int
            ) {
                isMeetingOngoing = helper.isMeetingOngoing()
            }

            override fun onMeetingParameterNotification(meetingParameter: MeetingParameter?) {}
        }
        helper.addMeetingServiceListener(listener)
        isMeetingOngoing = helper.isMeetingOngoing()
        onDispose {
            helper.removeMeetingServiceListener(listener)
        }
    }

    OpenEdXTheme {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            block?.let { blockData ->
                Text(
                    text = blockData.displayName,
                    style = MaterialTheme.appTypography.titleMedium,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(16.dp))

                if (isMeetingOngoing) {
                    MeetingInProgressCard(
                        onReturnClick = {
                            ZoomMeetingHelper.getInstance().returnToMeeting(context)
                        },
                        onLeaveClick = {
                            ZoomMeetingHelper.getInstance().leaveMeeting(false)
                        }
                    )
                } else {
                    val meetingInfo = blockData.meetingInfo
                    if (meetingInfo != null) {
                        if (meetingInfo.startTime.isNotEmpty()) {
                            Text(
                                text = stringResource(id = org.openedx.core.R.string.core_label_starting, meetingInfo.startTime),
                                style = MaterialTheme.appTypography.labelLarge,
                                color = MaterialTheme.appColors.textDark
                            )
                        }

                        Spacer(modifier = Modifier.height(32.dp))

                        Button(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                            enabled = meetingInfo.isSessionOngoing,
                            onClick = {
                                viewModel.markBlockCompleted()
                                ZoomMeetingHelper.getInstance().joinMeeting(
                                    context,
                                    meetingInfo.meetingId,
                                    meetingInfo.passcode,
                                    userName,
                                    userEmail
                                )
                            },
                            colors = ButtonDefaults.buttonColors(
                                backgroundColor = MaterialTheme.appColors.primary,
                                contentColor = Color.White
                            )
                        ) {
                            Text(
                                text = stringResource(id = R.string.course_zoom_join_meeting),
                                style = MaterialTheme.appTypography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        if (!meetingInfo.isSessionOngoing) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = stringResource(id = R.string.course_zoom_meeting_not_live),
                                style = MaterialTheme.appTypography.bodySmall,
                                color = MaterialTheme.appColors.error
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MeetingInProgressCard(
    onReturnClick: () -> Unit,
    onLeaveClick: () -> Unit
) {
    Card(
        elevation = 4.dp,
        shape = RoundedCornerShape(12.dp),
        backgroundColor = MaterialTheme.appColors.cardViewBackground,
        modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = stringResource(id = R.string.course_zoom_meeting_in_progress),
                style = MaterialTheme.appTypography.titleSmall,
                color = MaterialTheme.appColors.primary
            )
            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onLeaveClick,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.appColors.error)
                ) {
                    Text(stringResource(id = R.string.course_zoom_leave))
                }
                Button(
                    onClick = onReturnClick,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(backgroundColor = MaterialTheme.appColors.primary, contentColor = Color.White)
                ) {
                    Text(stringResource(id = R.string.course_zoom_return))
                }
            }
        }
    }
}
